@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.client

import io.snapbug.sdk.SnapbugApp
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.readBytes
import io.snapbug.sdk.core.SnapbugBinarySender
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.core.getAppInfos
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.getServerHost
import io.snapbug.sdk.model.SnapbugFileInfo
import io.snapbug.sdk.model.SnapbugMessageToServer
import io.snapbug.sdk.pairing.LobbyIdentity
import io.snapbug.sdk.pairing.PairingPersistence
import io.snapbug.sdk.pairing.PairingSource
import io.snapbug.sdk.pairing.PairingState
import io.snapbug.sdk.pairing.PairingStore
import io.ktor.http.encodeURLParameter
import io.snapbug.sdk.pairing.RelayHosts
import io.snapbug.sdk.pairing.createLobbyIdStore
import io.snapbug.sdk.pairing.createPairingStore
import io.snapbug.sdk.pairing.lobbyInstallId
import io.snapbug.sdk.model.toSnapbugMessageToServer
import io.snapbug.sdk.utils.currentTimeMillis
import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import io.snapbug.sdk.websocket.buildSnapbugWebSocketClient
import io.snapbug.desktop.BuildConfig
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import io.snapbug.sdk.core.SnapbugEncoder
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

class SnapbugClient internal constructor(
    private val context: SnapbugContext,
    private val serverHost: String? = null,
    relayHost: String? = null,
    roomCode: String? = null,
    private val webRtcTransport: WebRtcTransportBridge? = null,
    private val webSocketClient: SnapbugWebSocketClient = buildSnapbugWebSocketClient(),
    pairingStore: PairingStore = createPairingStore(context),
    private val lobbyIdStore: PairingStore = createLobbyIdStore(context),
    relayToken: String? = null,
    ownRelayHost: String? = null,
    private val webRtcUpgradeFirstPauseMs: Long = WEBRTC_UPGRADE_FIRST_PAUSE_MS,
    private val webRtcUpgradeMaxPauseMs: Long = WEBRTC_UPGRADE_MAX_PAUSE_MS,
) : SnapbugApp.Client, SnapbugMessageSender, SnapbugFileSender, SnapbugBinarySender {

    /**
     * Durable relay pairing. Without persistence the pairing lives only in
     * memory, so any restart drops it and the SDK falls back to the dead
     * localhost path until the user re-scans the QR code.
     */
    private val pairingPersistence = PairingPersistence(pairingStore)

    /**
     * Relays a room code without a host (typed six digits) and the lobby are tried on. The host
     * app's own relay (`SnapbugConfiguration.ownRelayHost`) replaces the public ones entirely —
     * such a phone must never reach out to the public relay.
     */
    internal val codeRelayHosts: List<String> =
        listOfNotNull(ownRelayHost?.trim()?.takeIf { it.isNotEmpty() }).ifEmpty { RelayHosts.DEFAULT_CANDIDATES }

    private val appInstance by lazy { currentTimeMillis() }
    private val appInfos by lazy { getAppInfos(context) }
    private val versionName by lazy { BuildConfig.APP_VERSION }

    /** The installation this SDK names to the relay, so another device with the code cannot evict it. */
    private val relayIdentity by lazy { relayIdentityQuery(appInfos.deviceId, appInfos.appPackageName, appInfos.deviceName) }

    /** Identity the lobby (project-key auto-pairing) presents for this install; id — see [lobbyInstallId]. */
    internal val lobbyIdentity: LobbyIdentity
        get() = LobbyIdentity(lobbyInstallId(lobbyIdStore), appInfos.deviceName, appInfos.appName, appInfos.appPackageName, appInfos.platform)

    /**
     * The relay pairing in effect (in memory: restored from disk at start, or set by
     * [updateRelay] / explicit config), with its [PairingSource]; `null` when unpaired.
     */
    internal fun currentPairing(): PairingState? {
        val host = relayHost ?: return null
        val room = roomCode ?: return null
        return PairingState(host, room, pairingSource)
    }
    @kotlin.concurrent.Volatile
    internal var address: String = serverHost ?: getServerHost(context)

    @kotlin.concurrent.Volatile
    internal var relayHost: String? = relayHost

    @kotlin.concurrent.Volatile
    internal var roomCode: String? = roomCode

    @kotlin.concurrent.Volatile
    internal var relayToken: String? = relayToken

    /** Who made the current pairing; explicit config counts as manual. Persisted with it. */
    @kotlin.concurrent.Volatile
    private var pairingSource: PairingSource = PairingSource.MANUAL

    /** Relay hosts still worth trying for [roomCode]; see [advanceRelayHostCandidate]. */
    @kotlin.concurrent.Volatile
    private var relayCandidates: List<String> = listOfNotNull(relayHost)

    @kotlin.concurrent.Volatile
    private var relayCandidateIndex: Int = 0

    init {
        // A configured room code with no host (RecorderApp's manual entry starting the SDK
        // for the first time) gets the same host search as a code entered later.
        if (relayHost == null && roomCode != null) {
            relayCandidates = codeRelayHosts
            this.relayHost = relayCandidates.first()
        }
        // Restore a previously-scanned pairing so reports keep flowing across
        // app restarts without re-scanning the QR code. Explicit config wins:
        // only restore when neither half was supplied at construction.
        if (this.relayHost == null && this.roomCode == null) {
            pairingPersistence.load()?.let { saved ->
                this.relayHost = saved.relayHost
                this.roomCode = saved.roomCode
                this.pairingSource = saved.source
                // The persisted host is the one that was actually being tried for this code,
                // so it is the only candidate worth restoring — a different relay would have
                // handed out a different code.
                this.relayCandidates = listOfNotNull(saved.relayHost)
                io.snapbug.sdk.SnapbugLogger.log(
                    "SnapbugClient restored persisted pairing relayHost=${saved.relayHost} room=${saved.roomCode}"
                )
            }
        }
    }

    /** Whether the current connection is via relay (affects file upload strategy). */
    @kotlin.concurrent.Volatile
    internal var viaRelay: Boolean = false
        private set

    /** Whether the current active connection is via WebRTC DataChannel. */
    @kotlin.concurrent.Volatile
    internal var viaWebRtc: Boolean = false
        private set

    private val json = Json { encodeDefaults = true }

    /** See [SnapbugApp.Client.desktopPeerPresent]; lives only for the relay WS connection. */
    private val relayDesktopPresent = MutableStateFlow(false)

    override val desktopPeerPresent: StateFlow<Boolean>?
        get() = if (viaRelay && !viaWebRtc) relayDesktopPresent.asStateFlow() else null

    /** Desktop's `webrtc` flag from the relay's `peerConnected`; `false` — no point retrying WebRTC. */
    @kotlin.concurrent.Volatile
    private var relayPeerWebRtcCapable: Boolean = true

    /**
     * Set by [io.snapbug.sdk.Snapbug] from the app lifecycle: a backgrounded app does not retry
     * WebRTC (the OS may freeze it mid-handshake, and the attempt takes the room's mobile slot).
     */
    @kotlin.concurrent.Volatile
    internal var appInForeground: Boolean = true

    /** Told when a relay-WS connection moved onto WebRTC by itself. */
    @kotlin.concurrent.Volatile
    internal var onUpgradedToWebRtc: (() -> Unit)? = null

    /**
     * The relay-WS session whose close means "connection lost". A session retired by the WebRTC
     * upgrade — the signaling WS displaces it from the room's mobile slot — closes silently.
     */
    @kotlin.concurrent.Volatile
    private var activeRelaySession: Any? = null

    /** Background retries of WebRTC while on the relay-WS fallback; see [scheduleWebRtcUpgrade]. */
    private var webRtcUpgradeJob: Job? = null
    private val webRtcUpgradeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** While the upgrade handshake runs, protocol messages ride the signaling WS (it holds the relay slot). */
    @kotlin.concurrent.Volatile
    private var upgradingToWebRtc: Boolean = false

    /** Coroutine scope for WebRTC message forwarding; cancelled on disconnect. */
    private var webRtcForwardingScope: CoroutineScope? = null

    /**
     * The close notification of the live DataChannel, handed out once: whoever notices the dead
     * channel first — the liveness poll or a send — restarts the connection loop. A send that
     * cleared the WebRTC state without reporting the close would leave the SDK "connected" to
     * nothing, never rejoining.
     */
    private var webRtcOnClosed: (() -> Unit)? = null
    private val webRtcOnClosedLock = SynchronizedObject()

    private fun takeWebRtcOnClosed(): (() -> Unit)? =
        synchronized(webRtcOnClosedLock) { webRtcOnClosed.also { webRtcOnClosed = null } }

    /** A send found the DataChannel down: drop it and report the close, unless the poll already did. */
    private fun dropDeadWebRtc() {
        val onClosed = takeWebRtcOnClosed()
        clearWebRtcState(disconnectTransport = true)
        onClosed?.invoke()
    }

    /**
     * Generation of the active transport (see [SnapbugBinarySender.transportEpoch]). Incremented
     * on any channel change: connection start and success ([connect]), connection close
     * (the `onClosed` wrapper), WebRTC state reset ([clearWebRtcState]). An extra increment
     * is safe — it only interrupts the current package transfer attempt, and the next queue
     * pass resumes it from the same offset; a missed increment is dangerous — frames of one
     * transfer would go over two different connections.
     */
    private var transportEpochValue: Long = 0L
    private val transportEpochLock = SynchronizedObject()

    override fun transportEpoch(): Long = synchronized(transportEpochLock) { transportEpochValue }

    private fun bumpTransportEpoch() {
        synchronized(transportEpochLock) { transportEpochValue++ }
    }

    @Throws(Throwable::class)
    override suspend fun connect(
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit
    ) {
        val currentRelayHost = relayHost
        val currentRoomCode = roomCode
        io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.connect relayHost=$currentRelayHost roomCode=$currentRoomCode webRtc=${webRtcTransport != null}")
        cancelWebRtcUpgrade()
        // Closing any connection (WS or DataChannel) is a transport change: a package transfer
        // started on it must abort right away, not wait for the frame send timeout.
        val onTransportClosed: () -> Unit = {
            bumpTransportEpoch()
            onClosed()
        }
        connectTransport(currentRelayHost, currentRoomCode, onTransportClosed, onMessageReceived)
        // A new connection is established: a transfer started before it (including in the gap
        // between resetting the old channel and the new one becoming ready) does not belong to it.
        bumpTransportEpoch()
    }

    private suspend fun connectTransport(
        currentRelayHost: String?,
        currentRoomCode: String?,
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
    ) {
        if (currentRelayHost != null && currentRoomCode != null) {
            if (webRtcTransport != null) {
                val webRtcOk = tryWebRtc(currentRelayHost, currentRoomCode, onClosed, onMessageReceived)
                if (webRtcOk) return
                io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: WebRTC failed, falling back to WebSocket relay")
            }
            connectRelay(currentRelayHost, currentRoomCode, onClosed, onMessageReceived)
            if (webRtcTransport != null) scheduleWebRtcUpgrade(currentRelayHost, currentRoomCode, onClosed, onMessageReceived)
        } else {
            connectDirect(onClosed, onMessageReceived)
        }
    }

    /**
     * Attempt a WebRTC DataChannel connection.
     * Returns `true` if connected within the timeout and message forwarding is set up.
     */
    private suspend fun tryWebRtc(
        relayHost: String,
        roomCode: String,
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
    ): Boolean {
        val transport = webRtcTransport ?: return false
        clearWebRtcState(disconnectTransport = true)
        try {
            transport.connect(relayHost, roomCode, relayToken, relayIdentity)
            val connected = transport.awaitConnected(timeoutMs = WEBRTC_CONNECT_TIMEOUT_MS)
            if (!connected) {
                transport.disconnect()
                return false
            }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            webRtcForwardingScope = scope
            scope.launch { transport.incomingMessages.collect { msg -> onMessageReceived(msg) } }
            activateWebRtc(transport, scope, onClosed)
            return true
        } catch (t: Throwable) {
            io.snapbug.sdk.SnapbugLogger.logError("WebRTC connection error", t)
            try { transport.disconnect() } catch (e: Throwable) {
                io.snapbug.sdk.SnapbugLogger.logError("WebRTC disconnect error", e)
            }
            return false
        }
    }

    /** The DataChannel is OPEN: it becomes the transport, and its death is reported once via [onClosed]. */
    private fun activateWebRtc(transport: WebRtcTransportBridge, scope: CoroutineScope, onClosed: () -> Unit) {
        viaRelay = true
        viaWebRtc = true
        synchronized(webRtcOnClosedLock) { webRtcOnClosed = onClosed }
        scope.launch {
            // incomingMessages is a SharedFlow and never completes, so a dead
            // DataChannel (ICE failure, OS froze the process, peer gone) must be
            // detected by polling the transport state; onClosed() lets the SDK's
            // connection loop rebuild the channel.
            while (transport.isConnected) {
                kotlinx.coroutines.delay(WEBRTC_LIVENESS_POLL_MS)
            }
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: WebRTC transport disconnected, notifying onClosed")
            takeWebRtcOnClosed()?.invoke()
        }
    }

    /**
     * On the relay-WS fallback (the desktop's WebRTC was not up yet) keep retrying WebRTC in the
     * background, pausing [webRtcUpgradeFirstPauseMs] and doubling up to [webRtcUpgradeMaxPauseMs].
     * Otherwise the phone would stay on the relay until the next disconnect. Only while the app is
     * foregrounded and a WebRTC-capable desktop is in the room.
     */
    private fun scheduleWebRtcUpgrade(
        relayHost: String,
        roomCode: String,
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
    ) {
        cancelWebRtcUpgrade()
        webRtcUpgradeJob = webRtcUpgradeScope.launch {
            var pause = webRtcUpgradeFirstPauseMs
            while (true) {
                delay(pause)
                if (!appInForeground || !relayDesktopPresent.value || !relayPeerWebRtcCapable) continue
                if (upgradeToWebRtc(relayHost, roomCode, onClosed, onMessageReceived) != false) return@launch
                pause = minOf(pause * 2, webRtcUpgradeMaxPauseMs)
            }
        }
    }

    private fun cancelWebRtcUpgrade() {
        webRtcUpgradeJob?.cancel()
        webRtcUpgradeJob = null
        upgradingToWebRtc = false
    }

    /**
     * One relay-WS → WebRTC handover. The signaling WS joins as the same installation, so the relay
     * hands it the room's mobile slot and closes the relay WS — that close is not a disconnect
     * (its session is retired first), and until the DataChannel is OPEN messages go both ways over
     * the signaling WS. A failed handshake rebuilds the relay WS with the same callbacks; only if
     * that fails too is the connection reported closed. `true` — the transport is WebRTC now,
     * `false` — back on a relay WS, `null` — the connection is gone (already reported).
     */
    private suspend fun upgradeToWebRtc(
        relayHost: String,
        roomCode: String,
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
    ): Boolean? {
        val transport = webRtcTransport ?: return false
        io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: on relay WS, retrying WebRTC")
        activeRelaySession = null
        // A package transfer on the relay WS is about to lose its socket: abort it now, the
        // sender resumes from the same offset on the new transport.
        bumpTransportEpoch()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        webRtcForwardingScope = scope
        upgradingToWebRtc = true
        val connected = try {
            scope.launch { transport.incomingMessages.collect { msg -> onMessageReceived(msg) } }
            transport.connect(relayHost, roomCode, relayToken, relayIdentity)
            transport.awaitConnected(timeoutMs = WEBRTC_CONNECT_TIMEOUT_MS)
        } catch (c: kotlinx.coroutines.CancellationException) {
            upgradingToWebRtc = false
            throw c
        } catch (t: Throwable) {
            io.snapbug.sdk.SnapbugLogger.logError("WebRTC upgrade error", t)
            false
        }
        upgradingToWebRtc = false
        if (connected) {
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: moved from relay WS to WebRTC")
            activateWebRtc(transport, scope, onClosed)
            // A relay WS the relay has not displaced yet goes now; its close is silent (retired).
            webSocketClient.disconnect()
            bumpTransportEpoch()
            onUpgradedToWebRtc?.invoke()
            return true
        }
        io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: WebRTC still unavailable, back to relay WS")
        try {
            // The old relay WS may or may not have been displaced; a fresh one is the only state we know.
            webSocketClient.disconnect()
            connectRelay(relayHost, roomCode, onClosed, onMessageReceived, resetPresence = false)
            webSocketClient.sendPendingMessages()
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            io.snapbug.sdk.SnapbugLogger.logError("Relay WS rebuild after WebRTC upgrade failed", t)
            onClosed()
            return null
        }
        return false
    }

    private suspend fun connectDirect(
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
    ) {
        clearWebRtcState(disconnectTransport = true)
        viaRelay = false
        webSocketClient.connect(
            address = address,
            port = SNAPBUG_WEBSOCKET_PORT,
            onMessageReceived = onMessageReceived,
            onClosed = onClosed,
        )
    }

    private suspend fun connectRelay(
        relayHost: String,
        roomCode: String,
        onClosed: () -> Unit,
        onMessageReceived: (message: String) -> Unit,
        // A rebuild after a failed WebRTC upgrade goes back into the room the desktop is in: dropping
        // the presence would flash "Connecting" and re-send bonjour on every retry.
        resetPresence: Boolean = true,
    ) {
        clearWebRtcState(disconnectTransport = true)
        viaRelay = true
        val session = Any()
        activeRelaySession = session
        val host = relayHost.substringBefore(":")
        val wsProtocol = if (host == "localhost" || host.startsWith("127.") || host == "0.0.0.0") "ws" else "wss"
        val url = buildRelayWsUrl(wsProtocol, relayHost, roomCode, relayToken, relayIdentity)

        if (resetPresence) {
            relayDesktopPresent.value = false
            relayPeerWebRtcCapable = true
        }
        webSocketClient.connectUrl(
            url = url,
            onMessageReceived = { text ->
                when (relayControlKind(text)) {
                    // A room has exactly two roles: for mobile the "peer" is always the desktop.
                    "peerConnected" -> {
                        relayPeerWebRtcCapable = relayPeerWebRtcFlag(text)
                        relayDesktopPresent.value = true
                    }
                    "peerDisconnected" -> relayDesktopPresent.value = false
                    // Other control frames (pong) are not addressed to plugins.
                    is String -> Unit
                    else -> {
                        // Old relay without control frames: any desktop message proves the peer.
                        relayDesktopPresent.value = true
                        onMessageReceived(text)
                    }
                }
            },
            onClosed = close@{
                if (activeRelaySession !== session) return@close
                // onClosed first: the presence observer must see the session already closed
                // and not overwrite the post-close state with its Connecting.
                onClosed()
                relayDesktopPresent.value = false
            },
        )
    }

    override suspend fun disconnect() {
        cancelWebRtcUpgrade()
        clearWebRtcState(disconnectTransport = true)
        webSocketClient.disconnect()
    }

    override suspend fun send(
        plugin: String,
        method: String,
        body: String,
    ) = sendInternal(plugin, method, body, queueIfOffline = true)

    override suspend fun sendImmediate(
        plugin: String,
        method: String,
        body: String,
    ) = sendInternal(plugin, method, body, queueIfOffline = false)

    private suspend fun sendInternal(
        plugin: String,
        method: String,
        body: String,
        queueIfOffline: Boolean,
    ) {
        val message = SnapbugMessageToServer(
            deviceId = appInfos.deviceId,
            plugin = plugin,
            body = body,
            appName = appInfos.appName,
            appPackageName = appInfos.appPackageName,
            method = method,
            deviceName = appInfos.deviceName,
            appInstance = appInstance,
            platform = appInfos.platform,
            versionName = versionName,
        ).toSnapbugMessageToServer()

        // Mid-handover the signaling WS holds the relay slot; the relay WS is being displaced.
        if (upgradingToWebRtc && queueIfOffline && webRtcTransport?.sendRelayText(message) == true) return

        val useWebRtc = viaWebRtc && webRtcTransport?.isConnected == true
        if (viaWebRtc && !useWebRtc) {
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.send: viaWebRtc=true but transport disconnected, clearing WebRTC state")
            dropDeadWebRtc()
        }

        try {
            sendProtocolMessage(
                message = message,
                viaWebRtc = useWebRtc,
                transport = webRtcTransport,
                webSocketClient = webSocketClient,
                queueIfOffline = queueIfOffline,
            )
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (e: IllegalStateException) {
            // Plugins call send() fire-and-forget from scopes without a handler, so a throw here
            // crashes the host app. A failed DataChannel send is the same dead transport as above.
            if (!queueIfOffline || !useWebRtc) throw e
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.send: ${e.message}, falling back to relay queue")
            dropDeadWebRtc()
            webSocketClient.sendMessage(message)
        }
    }

    @SnapbugMarker
    override suspend fun send(
        file: SnapbugFile,
        infos: SnapbugFileInfo,
    ) {
        if (!viaRelay) {
            // Without a relay pair the file has nowhere to go: an HTTP fallback to
            // `localhost:9024/upload` is unreachable from a real device. Better to refuse right away
            // than to wait for a reply that never comes.
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.send(file): not paired via relay, file ${infos.path} not sent")
            throw IllegalStateException("file transfer unavailable: SDK is not paired via relay")
        }
        if (viaWebRtc && webRtcTransport?.isConnected != true) {
            io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.send(file): viaWebRtc=true but transport disconnected, clearing WebRTC state")
            dropDeadWebRtc()
        }
        sendFileViaRelay(file, infos)
    }

    private suspend fun sendFileViaRelay(file: SnapbugFile, infos: SnapbugFileInfo) {
        val fileBytes = file.readBytes()
        sendRelayFile(
            fileBytes = fileBytes,
            infos = infos,
            viaWebRtc = viaWebRtc,
            transport = webRtcTransport,
            webSocketClient = webSocketClient,
            deviceId = appInfos.deviceId,
            appPackageName = appInfos.appPackageName,
            appInstance = appInstance,
            json = json,
        )
    }

    /**
     * A binary frame of a `.snapbug` package over the active transport, bypassing the offline queue.
     * Before sending it waits until the channel buffer drops to [BINARY_BUFFER_LIMIT]:
     * for DataChannel — `bufferedAmount`, for WebSocket — the socket queue. If it doesn't drop
     * within [BINARY_STALL_MS] — false, the transfer is considered stalled.
     */
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean {
        val rtc = webRtcTransport
        if (viaWebRtc) {
            // The active transport is DataChannel. If it is no longer connected, the frame must not
            // silently go to the WebSocket: it may not be connected at all (in WebRTC mode
            // there is no separate WS), and the desktop would take the chunk as coming from another source.
            if (rtc == null || !rtc.isConnected) {
                io.snapbug.sdk.SnapbugLogger.log("SnapbugClient.sendBinaryFrame: viaWebRtc=true but data channel is not connected, frame refused")
                return false
            }
            if (!awaitBelow(BINARY_BUFFER_LIMIT) { rtc.bufferedAmount() }) return false
            return rtc.sendBinary(bytes)
        }
        if (!awaitBelow(BINARY_BUFFER_LIMIT) { webSocketClient.queuedBytes() }) return false
        return webSocketClient.sendBinaryFrame(bytes)
    }

    override suspend fun sendPendingMessages() {
        if (viaWebRtc) return
        webSocketClient.sendPendingMessages()
    }

    private fun clearWebRtcState(disconnectTransport: Boolean) {
        // WebRTC reset is a transport change (DataChannel closed or yields to WS).
        bumpTransportEpoch()
        synchronized(webRtcOnClosedLock) { webRtcOnClosed = null }
        webRtcForwardingScope?.cancel()
        webRtcForwardingScope = null
        if (disconnectTransport) {
            webRtcTransport?.disconnect()
        }
        viaWebRtc = false
    }

    /** Public pairing path (QR, typed code, deeplink, host app) — always [PairingSource.MANUAL]. */
    fun updateRelay(relayHost: String?, roomCode: String?, relayToken: String? = null) =
        updateRelay(relayHost, roomCode, relayToken, PairingSource.MANUAL)

    internal fun updateRelay(relayHost: String?, roomCode: String?, relayToken: String?, source: PairingSource) {
        // A room code with no host attached (manual six-digit entry) does not say which
        // relay minted it, so every known relay is a candidate. A host that came with the
        // code (QR pairing, an explicit config) is the only candidate there is.
        relayCandidates = when {
            roomCode == null -> emptyList()
            relayHost != null -> listOf(relayHost)
            else -> codeRelayHosts
        }
        relayCandidateIndex = 0
        // Source first: currentPairing() reads these one by one, and must never pair a new
        // manual room with a stale LOBBY source.
        pairingSource = source
        this.relayHost = relayCandidates.firstOrNull()
        this.roomCode = roomCode
        this.relayToken = relayToken
        // Persist so the pairing survives a restart; a null half clears it
        // (explicit unpair must not silently reconnect to a stale room).
        pairingPersistence.save(this.relayHost, roomCode, source)
    }

    /**
     * Settles on the relay host in use: this room answered here, so a reconnect must come
     * back to it rather than resume walking the candidates.
     */
    override fun pinRelayHostCandidate() {
        val current = relayHost ?: return
        if (relayCandidates.size <= 1) return
        io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: relay host settled on $current")
        relayCandidates = listOf(current)
        relayCandidateIndex = 0
    }

    /**
     * Points the current room code at the next untried relay host.
     *
     * Returns `true` when there was one — the caller should retry at once rather than back
     * off, since a wrong-relay rejection arrives within milliseconds and the user is still
     * waiting on the pairing screen. Returns `false` once every candidate has been tried in
     * this round (and rewinds to the first host, so the next backoff round starts over).
     */
    override fun advanceRelayHostCandidate(): Boolean {
        val candidates = relayCandidates
        if (roomCode == null || candidates.size <= 1) return false
        val next = relayCandidateIndex + 1
        if (next >= candidates.size) {
            relayCandidateIndex = 0
            relayHost = candidates.first()
            pairingPersistence.save(relayHost, roomCode, pairingSource)
            return false
        }
        relayCandidateIndex = next
        relayHost = candidates[next]
        // Keep the persisted pairing on the host actually being tried: when this one is the
        // right relay, a restart must not fall back to guessing from the top again.
        pairingPersistence.save(relayHost, roomCode, pairingSource)
        io.snapbug.sdk.SnapbugLogger.log("SnapbugClient: trying next relay host=$relayHost room=$roomCode")
        return true
    }

    companion object {
        private const val SNAPBUG_WEBSOCKET_PORT = 9023
        private const val WEBRTC_CONNECT_TIMEOUT_MS = 10_000L
        private const val WEBRTC_LIVENESS_POLL_MS = 2_000L
        private const val WEBRTC_UPGRADE_FIRST_PAUSE_MS = 30_000L
        private const val WEBRTC_UPGRADE_MAX_PAUSE_MS = 5 * 60_000L
    }
}

/** Channel buffer threshold for package binary frames and protocol message chunks: 1 MiB. */
private const val BINARY_BUFFER_LIMIT = 1L shl 20
/** How long to wait for the buffer to drain before declaring the send stalled. */
private const val BINARY_STALL_MS = 10_000L
private const val BINARY_POLL_MS = 20L

/** Waits until the channel queue drops to [limit]; false — it didn't within [BINARY_STALL_MS]. */
internal suspend fun awaitBelow(limit: Long, queued: () -> Long): Boolean {
    val deadline = currentTimeMillis() + BINARY_STALL_MS
    while (queued() > limit) {
        if (currentTimeMillis() > deadline) return false
        delay(BINARY_POLL_MS)
    }
    return true
}

/**
 * Builds the relay WebSocket URL for a mobile-role connection.
 *
 * The relay's mobile-join does not currently require a token (forward-compat
 * only): when [token] is null or blank, the URL is identical to the
 * token-free form used by all published SDK versions. A non-blank [token] is
 * appended as `&token=` so a future server-side tightening does not require
 * an SDK release.
 */
/** The `_relay` value of a relay control frame; `null` — a regular protocol message. */
internal fun relayControlKind(text: String): String? {
    if (!text.contains("\"_relay\"")) return null
    return runCatching {
        (Json.parseToJsonElement(text) as? JsonObject)?.get("_relay")?.jsonPrimitive?.contentOrNull
    }.getOrNull()
}

/** The desktop's `webrtc` flag in the relay's `peerConnected`; absent (older relay) counts as capable. */
internal fun relayPeerWebRtcFlag(text: String): Boolean = runCatching {
    (Json.parseToJsonElement(text) as? JsonObject)?.get("webrtc")?.jsonPrimitive?.booleanOrNull
}.getOrNull() ?: true

internal fun buildRelayWsUrl(scheme: String, relayHost: String, roomCode: String, token: String?, identity: String = ""): String {
    val base = "$scheme://$relayHost/relay/$roomCode?role=mobile$identity"
    val t = token?.trim()?.takeIf { it.isNotEmpty() } ?: return base
    return "$base&token=$t"
}

internal suspend fun sendProtocolMessage(
    message: String,
    viaWebRtc: Boolean,
    transport: WebRtcTransportBridge?,
    webSocketClient: SnapbugWebSocketClient,
    queueIfOffline: Boolean = true,
) {
    io.snapbug.sdk.SnapbugLogger.log(
        "SnapbugClient.sendProtocolMessage viaWebRtc=$viaWebRtc queueIfOffline=$queueIfOffline chars=${message.length}"
    )
    if (viaWebRtc) {
        val connectedTransport = transport?.takeIf { it.isConnected }
            ?: throw IllegalStateException("WebRTC message send requires an active DataChannel transport")
        val frames = splitForDataChannel(message)
        frames.forEach { frame ->
            // Without backpressure the message stream (logs, network, video frames) overflows the
            // DataChannel buffer, and libwebrtc closes the channel — an endless reconnect.
            if (!awaitBelow(BINARY_BUFFER_LIMIT) { connectedTransport.bufferedAmount() }) {
                io.snapbug.sdk.SnapbugLogger.log(
                    "SnapbugClient.sendProtocolMessage viaWebRtc buffer stalled frames=${frames.size}"
                )
                throw IllegalStateException("WebRTC DataChannel send buffer stalled")
            }
            if (!connectedTransport.send(frame)) {
                io.snapbug.sdk.SnapbugLogger.log(
                    "SnapbugClient.sendProtocolMessage viaWebRtc send failed frames=${frames.size}"
                )
                throw IllegalStateException("WebRTC DataChannel message send failed")
            }
        }
        return
    }

    if (queueIfOffline) {
        webSocketClient.sendMessage(message)
        return
    }
    val sent = webSocketClient.sendMessageImmediate(message)
    if (!sent) {
        throw IllegalStateException("WebSocket message send failed (socket not connected)")
    }
}

private const val WEBRTC_CHUNK_SIZE = 64 * 1024 // 64KB per DataChannel message

/**
 * Characters per protocol message chunk in the DataChannel. In the worst case (every
 * character is 3 bytes of UTF-8 or an escaped quote) a chunk takes ~48 KB —
 * far from the ~256 KB at which libwebrtc closes the channel.
 */
internal const val WEBRTC_MESSAGE_CHUNK_CHARS = 16 * 1024

/**
 * A message up to [WEBRTC_MESSAGE_CHUNK_CHARS] characters goes as is, a longer one —
 * as [WebRtcBinaryFrame.MessageChunk] frames. A surrogate pair is never split.
 */
@OptIn(ExperimentalUuidApi::class)
internal fun splitForDataChannel(
    message: String,
    messageId: String = Uuid.random().toString(),
    chunkChars: Int = WEBRTC_MESSAGE_CHUNK_CHARS,
): List<String> {
    if (message.length <= chunkChars) return listOf(message)
    val pieces = mutableListOf<String>()
    var offset = 0
    while (offset < message.length) {
        var end = minOf(offset + chunkChars, message.length)
        if (end < message.length && message[end - 1].isHighSurrogate()) end -= 1
        pieces += message.substring(offset, end)
        offset = end
    }
    return pieces.mapIndexed { index, data ->
        SnapbugEncoder.json.encodeToString(
            WebRtcBinaryFrame.MessageChunk(
                uploadId = messageId,
                index = index,
                count = pieces.size,
                data = data,
            )
        )
    }
}

@SnapbugMarker
internal suspend fun sendRelayFile(
    fileBytes: ByteArray,
    infos: SnapbugFileInfo,
    viaWebRtc: Boolean,
    transport: WebRtcTransportBridge?,
    webSocketClient: SnapbugWebSocketClient,
    deviceId: String,
    appPackageName: String,
    appInstance: Long,
    json: Json = Json { encodeDefaults = true },
) {
    if (viaWebRtc) {
        val connectedTransport = transport?.takeIf { it.isConnected }
            ?: throw IllegalStateException("WebRTC file send requires an active DataChannel transport")
        val uploadId = "${infos.requestId}:${infos.path}"
        io.snapbug.sdk.SnapbugLogger.log(
            "SnapbugClient.sendRelayFile viaWebRtc taskId=${infos.requestId} path=${infos.path} bytes=${fileBytes.size}"
        )
        val headerSent = connectedTransport.send(
            json.encodeToString(
                WebRtcBinaryFrame.FileHeader(
                    uploadId = uploadId,
                    taskId = infos.requestId,
                    path = infos.path,
                    mimeType = "application/octet-stream",
                    size = fileBytes.size.toLong(),
                    source = "snapbug",
                )
            )
        )
        io.snapbug.sdk.SnapbugLogger.log(
            "SnapbugClient.sendRelayFile viaWebRtc headerSent=$headerSent uploadId=$uploadId"
        )
        if (!headerSent) {
            throw IllegalStateException("WebRTC DataChannel file header send failed")
        }
        var offset = 0
        while (offset < fileBytes.size) {
            val end = minOf(offset + WEBRTC_CHUNK_SIZE, fileBytes.size)
            val chunk = fileBytes.copyOfRange(offset, end)
            val chunkSent = connectedTransport.sendBinary(chunk)
            if (!chunkSent) {
                throw IllegalStateException("WebRTC DataChannel binary chunk send failed at offset=$offset")
            }
            offset = end
        }
        io.snapbug.sdk.SnapbugLogger.log(
            "SnapbugClient.sendRelayFile viaWebRtc binarySent=true chunks=${(fileBytes.size + WEBRTC_CHUNK_SIZE - 1) / WEBRTC_CHUNK_SIZE} uploadId=$uploadId"
        )
        val completionSent = connectedTransport.send(
            json.encodeToString(
                WebRtcBinaryFrame.FileComplete(
                    uploadId = uploadId,
                    taskId = infos.requestId,
                )
            )
        )
        io.snapbug.sdk.SnapbugLogger.log(
            "SnapbugClient.sendRelayFile viaWebRtc completionSent=$completionSent uploadId=$uploadId"
        )
        if (!completionSent) {
            throw IllegalStateException("WebRTC DataChannel file completion send failed")
        }
        return
    }

    val header = json.encodeToString(
        RelayFileHeader(
            _relay = "fileUpload",
            deviceId = deviceId,
            requestId = infos.requestId,
            appPackageName = appPackageName,
            appInstance = appInstance.toString(),
            remotePath = infos.path,
            size = fileBytes.size.toLong(),
        )
    )
    io.snapbug.sdk.SnapbugLogger.log(
        "SnapbugClient.sendRelayFile viaWebSocket taskId=${infos.requestId} path=${infos.path} bytes=${fileBytes.size}"
    )
    // Both sends must go to a LIVE socket. The header intentionally bypasses the
    // offline queue: a queued header replayed after reconnect arrives without its
    // binary frame and leaves the desktop task stuck in UPLOADING forever. A
    // failed send throws so the sequential sender records the part as failed and
    // the report is not shown as delivered.
    val headerSent = webSocketClient.sendMessageImmediate(header)
    if (!headerSent) {
        throw IllegalStateException("WebSocket relay file header send failed for ${infos.requestId} path=${infos.path}")
    }
    val binarySent = webSocketClient.sendBinaryMessage(fileBytes)
    if (!binarySent) {
        throw IllegalStateException("WebSocket relay file binary send failed for ${infos.requestId} path=${infos.path} (${fileBytes.size} bytes)")
    }
    io.snapbug.sdk.SnapbugLogger.log(
        "SnapbugClient.sendRelayFile viaWebSocket binarySent=true taskId=${infos.requestId} path=${infos.path}"
    )
}

@Serializable
internal data class RelayFileHeader(
    val _relay: String,
    val deviceId: String,
    val requestId: String,
    val appPackageName: String,
    val appInstance: String,
    val remotePath: String,
    val size: Long,
)

/**
 * `&device=…&app=…&name=…` for the relay's mobile join. The relay keeps the mobile slot for
 * the named installation: another device that learned the code is held off until the desktop lets it in.
 */
internal fun relayIdentityQuery(deviceId: String, app: String, name: String): String = buildString {
    fun param(k: String, v: String) {
        val t = v.trim()
        if (t.isNotEmpty()) append('&').append(k).append('=').append(t.encodeURLParameter())
    }
    if (deviceId.isBlank()) return@buildString
    param("device", deviceId)
    param("app", app)
    param("name", name)
}
