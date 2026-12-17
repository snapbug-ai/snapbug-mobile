@file:OptIn(SnapbugMarker::class)

package io.snapbug.sdk

import io.snapbug.sdk.SnapbugApp.Client
import io.snapbug.sdk.bridge.SnapbugBridgeMessageListener
import io.snapbug.sdk.bridge.SnapbugBridgeConnectionListener
import io.snapbug.sdk.client.SnapbugClient
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.lifecycle.observeAppLifecycle
import io.snapbug.sdk.model.snapbugMessageFromServerFromJson
import io.snapbug.sdk.network.core.plugin.SnapbugNetworkPluginImpl
import io.snapbug.sdk.pairing.LobbyConnector
import io.snapbug.sdk.pairing.LobbyPairingSync
import io.snapbug.sdk.pairing.LobbyPresence
import io.snapbug.sdk.pairing.PairingSource
import io.snapbug.sdk.pairing.PairingState
import io.snapbug.sdk.websocket.buildSnapbugWebSocketClient
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Why a connection attempt failed, for UI that has to say more than "something went wrong".
 */
enum class SnapbugConnectionError {
    Unknown,

    /**
     * Every known relay refused the room code — a wrong or expired code, or the room's single
     * mobile slot momentarily taken. Raised once per pairing attempt so a UI can say so
     * without repeating itself on every retry of the (still running) reconnect loop.
     */
    RoomNotFound,
}

/** Connection state of the SDK. */
sealed interface SnapbugConnectionState {
    data object Disconnected : SnapbugConnectionState
    data object Connecting : SnapbugConnectionState
    data class Connected(val viaRelay: Boolean, val viaWebRtc: Boolean = false) : SnapbugConnectionState
    data class Error(
        val message: String,
        val reason: SnapbugConnectionError = SnapbugConnectionError.Unknown,
    ) : SnapbugConnectionState
}

class Snapbug internal constructor(
    private val scope: CoroutineScope,
    private val client: Client,
    private val context: SnapbugContext,
    private val serverAddressProvider: () -> String,
    private val updateRelayConfig: (relayHost: String?, roomCode: String?, serverHost: String?, relayToken: String?, source: PairingSource) -> Unit,
    private val updateServerHostConfig: (host: String) -> Unit,
    private val plugins: List<SnapbugPlugin>
) {
    internal constructor(
        config: SnapbugConfig,
        plugins: List<SnapbugPlugin>,
    ) : this(
        scope = config.scope,
        client = config.client,
        context = config.context,
        serverAddressProvider = { config.client.address },
        updateRelayConfig = { relayHost, roomCode, serverHost, relayToken, source ->
            config.client.updateRelay(relayHost, roomCode, relayToken, source)
            serverHost?.let { config.client.address = it }
        },
        updateServerHostConfig = { host ->
            config.client.address = host
        },
        plugins = plugins,
    )

    /** The server host (IP or hostname) this SDK instance connects to. */
    val serverAddress: String
        get() = serverAddressProvider()

    private val _connectionState = MutableStateFlow<SnapbugConnectionState>(SnapbugConnectionState.Disconnected)

    /** Observable connection state. */
    val connectionState: StateFlow<SnapbugConnectionState> = _connectionState.asStateFlow()

    private val _connectionEvents = MutableSharedFlow<SnapbugConnectionError>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * One-off connection news, for UI that has to react rather than render: a refused room
     * code lasts a single tick in [connectionState] before the next retry overwrites it with
     * Connecting, and a StateFlow only ever hands over the latest value.
     */
    val connectionEvents: SharedFlow<SnapbugConnectionError> = _connectionEvents.asSharedFlow()

    /** When true, the SDK will not auto-reconnect after disconnect. */
    @kotlin.concurrent.Volatile
    private var paused = false

    private val connectionLifecycleLock = object : SynchronizedObject() {}

    /** Guards against overlapping connect/retry loops. */
    private var connectionJob: Job? = null

    /** Watches for the desktop's presence in the current connection's relay room (see [start]). */
    private var desktopPresenceJob: Job? = null

    /** Keeps the phone in its project's lobby (see [startLobby]); started at most once. */
    private var lobbyJob: Job? = null

    private val _lobbyPresence = MutableStateFlow<LobbyPresence?>(null)

    /** The project-key lobby as the UI shows it; null — the app has no project key (no lobby). */
    internal val lobbyPresence: StateFlow<LobbyPresence?> = _lobbyPresence.asStateFlow()

    /** The desktop this SDK is paired with now: its room code, else the direct server host. */
    internal val pairingRoom: String?
        get() = (client as? SnapbugClient)?.let { it.roomCode ?: it.address }

    /** A QR/typed-code pairing is in force — it outranks the lobby until `updateRelay(null, null)`. */
    internal val hasManualPairing: Boolean
        get() = (client as? SnapbugClient)?.currentPairing()?.source == PairingSource.MANUAL

    /** Lobby glue ([attachLobby]): told when a manual pairing is dropped so the lobby can take over. */
    @kotlin.concurrent.Volatile
    internal var onManualPairingCleared: (() -> Unit)? = null

    /** Increments whenever lifecycle control should invalidate stale callbacks/retries. */
    @kotlin.concurrent.Volatile
    private var connectionGeneration: Long = 0

    /** Doubles the retry delay per failed attempt; reset on a successful connection. */
    private val retryBackoff = ReconnectBackoff()

    /** False while the host app is backgrounded; retries are parked then. */
    @kotlin.concurrent.Volatile
    private var inForeground = true

    /** Set when a retry was suppressed in background; triggers a reconnect on foreground. */
    @kotlin.concurrent.Volatile
    private var reconnectOnForeground = false

    @kotlin.concurrent.Volatile
    private var backgroundedAtMs = 0L

    /**
     * Armed when the user hands the SDK a pairing themselves, spent on the first refusal;
     * see [SnapbugConnectionError.RoomNotFound]. A pairing restored at startup never arms
     * it — the desktop simply not being up yet must not accuse the saved code.
     */
    @kotlin.concurrent.Volatile
    private var roomNotFoundArmed = false

    private val bridgeMessageListeners = mutableListOf<SnapbugBridgeMessageListener>()
    private val bridgeConnectionListeners = mutableListOf<SnapbugBridgeConnectionListener>()

    // region Bridge API — for Flutter, React Native, and other external platforms

    /**
     * Sends a plugin message to the Snapbug Desktop server.
     * Use this from platform bridges (Flutter/React Native) to forward
     * intercepted data (network requests, analytics events, etc.) through the SDK.
     */
    fun sendPluginMessage(plugin: String, method: String, body: String) {
        scope.launch {
            (client as? SnapbugMessageSender)?.send(
                plugin = plugin,
                method = method,
                body = if (plugin == Protocol.FromDevice.Network.Plugin) {
                    SnapbugNetworkPluginImpl.redactBridgeMessage(body)
                } else {
                    body
                },
            )
        }
    }

    /**
     * Registers a listener for messages received from the Snapbug Desktop server.
     * The listener is called for every incoming message, regardless of whether
     * a native plugin also handles it.
     */
    fun addBridgeMessageListener(listener: SnapbugBridgeMessageListener) {
        bridgeMessageListeners.add(listener)
    }

    /**
     * Removes a previously registered bridge message listener.
     */
    fun removeBridgeMessageListener(listener: SnapbugBridgeMessageListener) {
        bridgeMessageListeners.remove(listener)
    }

    /**
     * Registers a listener for connection state changes.
     * Called when the SDK connects to the Snapbug Desktop server.
     */
    fun addBridgeConnectionListener(listener: SnapbugBridgeConnectionListener) {
        bridgeConnectionListeners.add(listener)
    }

    /**
     * Removes a previously registered bridge connection listener.
     */
    fun removeBridgeConnectionListener(listener: SnapbugBridgeConnectionListener) {
        bridgeConnectionListeners.remove(listener)
    }

    // endregion

    /**
     * Disconnects from the server and stops auto-reconnect.
     * Call [reconnect] to resume.
     */
    fun disconnect() {
        val generation = synchronized(connectionLifecycleLock) {
            paused = true
            nextConnectionGenerationLocked().also {
                cancelConnectionJobLocked()
            }
        }
        _connectionState.value = SnapbugConnectionState.Disconnected
        scope.launch {
            if (isCurrentGeneration(generation)) {
                client.disconnect()
            }
        }
    }

    /**
     * Resumes auto-reconnect and triggers a connection attempt.
     */
    fun reconnect() {
        val generation = synchronized(connectionLifecycleLock) {
            paused = false
            nextConnectionGenerationLocked()
        }
        roomNotFoundArmed = true
        retryBackoff.reset()
        launchConnectionJob(generation, disconnectFirst = true)
    }

    /**
     * Updates the server host and triggers a reconnection.
     * Use after scanning a QR code or receiving a new address from the user.
     */
    fun updateServerHost(host: String) {
        val generation = synchronized(connectionLifecycleLock) {
            paused = false
            updateServerHostConfig(host)
            nextConnectionGenerationLocked()
        }
        retryBackoff.reset()
        launchConnectionJob(generation, disconnectFirst = true)
    }

    /**
     * Updates relay connection parameters and triggers a reconnection.
     * Use after scanning a QR code or entering a room code.
     *
     * A pairing made here is manual and outranks the project-key lobby: while it exists the lobby
     * never moves the phone, also after an app restart. `updateRelay(null, null)` drops it and
     * hands the phone back to the lobby (its current assignment, if any, is applied at once).
     */
    fun updateRelay(relayHost: String?, roomCode: String?, serverHost: String? = null, relayToken: String? = null) {
        applyRelay(relayHost, roomCode, serverHost, relayToken, PairingSource.MANUAL)
        // Only an unpair hands over; a typed code (relayHost = null, roomCode set) is a new manual pairing.
        if (roomCode == null) onManualPairingCleared?.invoke()
    }

    /**
     * Lobby-only path: records [PairingSource.LOBBY]. The "is there a manual pairing?" check runs
     * under the same lock as [updateRelay], so a QR scan racing a lobby `bound` can't be overwritten.
     * Returns false when skipped.
     */
    internal fun updateRelayFromLobby(relayHost: String?, roomCode: String?, current: () -> PairingState?): Boolean =
        applyRelay(relayHost, roomCode, serverHost = null, relayToken = null, source = PairingSource.LOBBY) {
            current()?.source != PairingSource.MANUAL
        }

    private fun applyRelay(
        relayHost: String?,
        roomCode: String?,
        serverHost: String?,
        relayToken: String?,
        source: PairingSource,
        guard: () -> Boolean = { true },
    ): Boolean {
        val generation = synchronized(connectionLifecycleLock) {
            if (!guard()) return@synchronized null
            paused = false
            updateRelayConfig(relayHost, roomCode, serverHost, relayToken, source)
            nextConnectionGenerationLocked()
        }
        if (generation == null) {
            SnapbugLogger.log("updateRelay skipped: $source must not replace a manual pairing")
            return false
        }
        SnapbugLogger.log("updateRelay relayHost=$relayHost roomCode=$roomCode serverHost=$serverHost source=$source")
        roomNotFoundArmed = true
        retryBackoff.reset()
        launchConnectionJob(generation, disconnectFirst = true)
        return true
    }

    /** Builds the lobby glue over [current] and wires the manual-unpair hand-over. */
    internal fun attachLobby(current: () -> PairingState?): LobbyPairingSync {
        // (null, null) = forget the pairing (persisted slot cleared) and reconnect bare.
        val sync = LobbyPairingSync(
            current = current,
            update = { host, room -> updateRelayFromLobby(host, room, current) },
            log = SnapbugLogger::log,
        )
        onManualPairingCleared = sync::onManualCleared
        return sync
    }

    /**
     * Joins the project's lobby on the License Server with [projectKey] (`sb_pub_…`) and keeps
     * the SDK's relay pairing in sync with whichever desktop claims this phone — no QR or
     * manual room code needed. Idempotent: a second call is a no-op, since the lobby connector
     * itself runs forever (see [LobbyConnector.run]).
     *
     * Precedence: a manual pairing ([updateRelay]) wins; the lobby applies its rooms only while
     * there is none (see [LobbyPairingSync]).
     */
    internal fun startLobby(projectKey: String) {
        if (lobbyJob != null) return
        val snapbugClient = client as? SnapbugClient ?: return
        val identity = snapbugClient.lobbyIdentity
        val sync = attachLobby(snapbugClient::currentPairing)
        _lobbyPresence.value = LobbyPresence.CONNECTING
        lobbyJob = scope.launch {
            LobbyConnector(
                projectKey = projectKey,
                identity = identity,
                hosts = snapbugClient.codeRelayHosts,
                socketFactory = ::buildSnapbugWebSocketClient,
                onBound = sync::onBound,
                onWaiting = sync::onWaiting,
                onPresence = { _lobbyPresence.value = it },
            ).run()
        }
    }

    init {
        (client as? SnapbugClient)?.onUpgradedToWebRtc = {
            if (_connectionState.value is SnapbugConnectionState.Connected) {
                _connectionState.value = SnapbugConnectionState.Connected(viaRelay = true, viaWebRtc = true)
            }
        }
        observeAppLifecycle(
            context = context,
            onForeground = ::onAppForegrounded,
            onBackground = ::onAppBackgrounded,
        )
        scheduleStart(disconnectFirst = false)
    }

    private fun onAppBackgrounded() {
        inForeground = false
        (client as? SnapbugClient)?.appInForeground = false
        backgroundedAtMs = io.snapbug.sdk.utils.currentTimeMillis()
    }

    private fun onAppForegrounded() {
        inForeground = true
        (client as? SnapbugClient)?.appInForeground = true
        if (paused) return
        val backgroundedForMs = io.snapbug.sdk.utils.currentTimeMillis() - backgroundedAtMs
        val state = _connectionState.value
        val needsReconnect = when {
            reconnectOnForeground -> true
            state is SnapbugConnectionState.Disconnected || state is SnapbugConnectionState.Error -> true
            // The OS may have frozen the process while backgrounded, silently killing the
            // WebRTC channel without any local state change. After a long background stint
            // a Connected state cannot be trusted — rebuild the channel.
            state is SnapbugConnectionState.Connected &&
                backgroundedAtMs > 0 && backgroundedForMs >= FORCE_RECONNECT_AFTER_BACKGROUND_MS -> true
            else -> false
        }
        if (needsReconnect) {
            reconnectOnForeground = false
            retryBackoff.reset()
            SnapbugLogger.log(
                "App foregrounded, reconnecting (state=$state backgroundedForMs=$backgroundedForMs)"
            )
            scheduleStart(disconnectFirst = true)
        }
    }

    private fun scheduleStart(disconnectFirst: Boolean) {
        val generation = synchronized(connectionLifecycleLock) {
            nextConnectionGenerationLocked()
        }
        launchConnectionJob(generation, disconnectFirst)
    }

    private fun launchConnectionJob(generation: Long, disconnectFirst: Boolean) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            if (disconnectFirst && isCurrentGeneration(generation)) {
                client.disconnect()
            }
            if (isCurrentGeneration(generation) && !paused) {
                start(
                    client = client,
                    context = context,
                    generation = generation,
                )
            }
        }
        synchronized(connectionLifecycleLock) {
            if (!isCurrentGenerationLocked(generation)) {
                job.cancel()
                return
            }
            cancelConnectionJobLocked()
            connectionJob = job
        }
        job.start()
    }

    private suspend fun start(client: Client, context: SnapbugContext, generation: Long) {
        if (!isCurrentGeneration(generation) || paused) return
        _connectionState.value = SnapbugConnectionState.Connecting
        SnapbugLogger.log("start() connection attempt")
        try {
            val connectedAtMs = io.snapbug.sdk.utils.currentTimeMillis()
            var receivedMessage = false
            var closed = false

            // Bound the connect phase: transports (WebRTC / relay / WebSocket handshake)
            // can suspend indefinitely (e.g. relay peer never joins, TLS handshake stalls)
            // without throwing, which would freeze the state in Connecting forever.
            // On timeout, tear down and fall through to the Error + retry path below.
            val established = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                client.connect(
                    onClosed = {
                        if (!isCurrentGeneration(generation)) return@connect
                        SnapbugLogger.log("Client - Closed")
                        closed = true
                        val elapsedMs = io.snapbug.sdk.utils.currentTimeMillis() - connectedAtMs
                        // A code typed by hand carries no relay host, so the SDK walks the
                        // known relays for it. Nothing was ever received on this one, so it
                        // is still a guess: move to the next host and retry at once, while
                        // the user is still waiting on the pairing screen.
                        if (!receivedMessage && client.advanceRelayHostCandidate()) {
                            _connectionState.value = SnapbugConnectionState.Connecting
                            if (!paused) {
                                if (inForeground) {
                                    scheduleStart(disconnectFirst = false)
                                } else {
                                    reconnectOnForeground = true
                                }
                            }
                            return@connect
                        }
                        val armed = roomNotFoundArmed && !receivedMessage
                        if (armed) {
                            roomNotFoundArmed = false
                            _connectionEvents.tryEmit(SnapbugConnectionError.RoomNotFound)
                        }
                        _connectionState.value = connectionStateAfterClose(
                            receivedMessage = receivedMessage,
                            elapsedMs = elapsedMs,
                            roomNotFoundArmed = armed,
                        )
                        if (!paused) {
                            if (!inForeground) {
                                // Backgrounded: the OS may freeze us mid-retry and a background
                                // retry loop only squats the relay room's single mobile slot.
                                reconnectOnForeground = true
                            } else if (shouldBackOffAfterClose(receivedMessage)) {
                                scheduleRetryAfterBackoff(generation)
                            } else {
                                scheduleStart(disconnectFirst = false)
                            }
                        }
                    },
                    onMessageReceived = { message ->
                        if (!receivedMessage) {
                            // First byte back from the room proves this relay host is the one
                            // holding it; stop treating the others as candidates.
                            client.pinRelayHostCandidate()
                            // ...and that a peer is really there: only now is the backoff
                            // earned back. An open socket alone proves nothing — the relay
                            // fallback opens one to an empty room too.
                            if (isCurrentGeneration(generation)) retryBackoff.reset()
                        }
                        receivedMessage = true
                        onMessageReceived(message)
                    }
                )
                true
            }
            if (established == null) {
                if (!isCurrentGeneration(generation) || paused) return
                SnapbugLogger.logError("start() connect timed out after ${CONNECT_TIMEOUT_MS}ms", null)
                runCatching { client.disconnect() }
                // An unanswered relay host is as likely to be the wrong guess as an unreachable
                // one — try the next candidate before falling back to the backoff.
                if (client.advanceRelayHostCandidate()) {
                    _connectionState.value = SnapbugConnectionState.Connecting
                    scheduleStart(disconnectFirst = false)
                    return
                }
                _connectionState.value = SnapbugConnectionState.Error("Connection timed out")
                retryAfterBackoff(generation)
                return
            }

            // A transport whose session ended returns from connect() just like one that came up.
            // Reporting Connected here would both lie to the UI and reset the backoff on every
            // rejection, turning the retry loop into a fixed-cadence hammer on the relay.
            // The close callback already armed the retry, so there is nothing left to do.
            if (closed) return

            if (!isCurrentGeneration(generation) || paused) return
            val desktopPresent = client.desktopPeerPresent
            if (desktopPresent == null) {
                // The backoff is reset on the first message received, not here: a transport may
                // come up before the desktop has said a word.
                markConnected(client)
                return
            }
            // The relay WS is open, but that is not the desktop yet: the relay admits mobile even
            // into an orphaned room left after a daemon restart. "Connected" holds only while the
            // relay confirms the peer; if it left and came back (daemon restart into the same
            // room), bonjour and the queue start over.
            SnapbugLogger.log("start() relay socket open, waiting for the desktop to join the room")
            val presenceJob = scope.launch {
                desktopPresent.collect { present ->
                    if (!isCurrentGeneration(generation) || paused || closed) return@collect
                    if (present) {
                        receivedMessage = true
                        client.pinRelayHostCandidate()
                        retryBackoff.reset()
                        markConnected(client)
                    } else {
                        _connectionState.value = SnapbugConnectionState.Connecting
                    }
                }
            }
            synchronized(connectionLifecycleLock) {
                if (isCurrentGenerationLocked(generation)) {
                    desktopPresenceJob?.cancel()
                    desktopPresenceJob = presenceJob
                } else {
                    presenceJob.cancel()
                }
            }
        } catch (cancellation: CancellationException) {
            // Superseded by a newer attempt: it owns the state and the retry from here on.
            throw cancellation
        } catch (t: Throwable) {
            SnapbugLogger.logError("start() failed", t)
            if (t.message?.contains("CLEARTEXT communication to localhost not permitted by network security policy") == true) {
                _connectionState.value = SnapbugConnectionState.Error(t.message ?: "CLEARTEXT error")
                withContext(Dispatchers.Main) {
                    displayClearTextError(context = context)
                }
            } else {
                _connectionState.value = SnapbugConnectionState.Error(t.message ?: "Connection failed")
                SnapbugLogger.logError("Connection error", t)
                retryAfterBackoff(generation)
            }
        }
    }

    private suspend fun markConnected(client: Client) {
        val snapbugClient = client as? SnapbugClient
        _connectionState.value = SnapbugConnectionState.Connected(
            viaRelay = snapbugClient?.viaRelay ?: false,
            viaWebRtc = snapbugClient?.viaWebRtc ?: false,
        )

        plugins.forEach { it.onConnectedToServer() }
        bridgeConnectionListeners.forEach { it.onConnected() }

        (client as? SnapbugMessageSender)?.let {
            it.send("bonjour", method = "bonjour", body = "bonjour")
            it.sendPendingMessages()
        }
    }

    /**
     * Non-suspending [retryAfterBackoff], for the transport's close callback: the delay must not
     * block the callback, and the reconnect has to go through [scheduleStart] so it is tracked
     * like any other connection attempt.
     */
    private fun scheduleRetryAfterBackoff(generation: Long) {
        scope.launch {
            delay(retryBackoff.nextDelayMs())
            restartAfterBackoff(generation)
        }
    }

    private suspend fun retryAfterBackoff(generation: Long) {
        if (paused || !isCurrentGeneration(generation)) return
        if (!inForeground) {
            reconnectOnForeground = true
            SnapbugLogger.log("App in background, parking reconnect until foreground")
            return
        }
        delay(retryBackoff.nextDelayMs())
        restartAfterBackoff(generation)
    }

    /**
     * Starts the next attempt after a backoff delay, but only if [generation] is still the live
     * one — and takes a fresh generation for the attempt it starts.
     *
     * Both matter. Rejections and closes can each arm a retry, so several chains end up armed at
     * once; without the generation check they all fire, and without a fresh generation none of
     * them invalidates the others. That is what happened against the relay: a room holds exactly
     * one mobile slot, and every new connection evicts the previous one — so parallel chains kept
     * evicting *each other's* sockets, every close looked like a rejection, and the device could
     * never settle even after the room was free. Taking a new generation here collapses the
     * chains back down to one.
     */
    private fun restartAfterBackoff(generation: Long) {
        if (paused || !isCurrentGeneration(generation)) return
        if (!inForeground) {
            reconnectOnForeground = true
            return
        }
        scheduleStart(disconnectFirst = true)
    }

    private fun onMessageReceived(message: String) {
        SnapbugLogger.log("Message received")
        scope.launch(Dispatchers.IO) {
            snapbugMessageFromServerFromJson(message)?.let { messageFromServer ->
                plugins.find { it.key == messageFromServer.plugin }
                    ?.onMessageReceived(
                        method = messageFromServer.method,
                        body = messageFromServer.body,
                    )

                bridgeMessageListeners.forEach {
                    it.onMessageReceived(
                        plugin = messageFromServer.plugin,
                        method = messageFromServer.method,
                        body = messageFromServer.body,
                    )
                }
            }
        }
    }

    private fun cancelConnectionJob() {
        synchronized(connectionLifecycleLock) {
            cancelConnectionJobLocked()
        }
    }

    private fun nextConnectionGenerationLocked(): Long {
        connectionGeneration += 1
        return connectionGeneration
    }

    private fun cancelConnectionJobLocked() {
        connectionJob?.cancel()
        connectionJob = null
        desktopPresenceJob?.cancel()
        desktopPresenceJob = null
    }

    private fun isCurrentGenerationLocked(generation: Long): Boolean = connectionGeneration == generation

    private fun isCurrentGeneration(generation: Long): Boolean = connectionGeneration == generation

    fun <T : SnapbugPlugin> getPlugin(pluginClass: kotlin.reflect.KClass<T>): T? =
        plugins.firstOrNull { pluginClass.isInstance(it) } as? T

    companion object {
        var instance: Snapbug? = null
            get() = field
            internal set

        /**
         * Upper bound for establishing a connection (handshake / relay peer / WebRTC).
         * Must comfortably exceed the internal WebRTC connect timeout (10s) plus the
         * subsequent WebSocket-relay fallback, otherwise a legitimately slow connect
         * would be aborted. If exceeded, the attempt fails to Error and auto-retries
         * instead of hanging in Connecting forever.
         */
        private const val CONNECT_TIMEOUT_MS = 30_000L

        /**
         * After this long in the background a Connected state is presumed stale:
         * the OS freezer kills WebRTC channels without any local callback, so a
         * foreground return past this threshold forces a fresh connection.
         */
        private const val FORCE_RECONNECT_AFTER_BACKGROUND_MS = 60_000L
    }

}

/** Below this, a close with nothing received reads as the relay refusing the room outright. */
private const val REJECTION_WINDOW_MS = 3_000L

/**
 * What a closed connection means for the UI. A socket that never carried a message is a
 * room the relay would not let us into; how long that took says nothing, because the
 * WebRTC path needs seconds to notice the hang-up. [roomNotFoundArmed] is what makes the
 * difference between a code the user just typed — worth an explanation — and the endless
 * retry loop behind it, which must stay quiet.
 */
internal fun connectionStateAfterClose(
    receivedMessage: Boolean,
    elapsedMs: Long,
    roomNotFoundArmed: Boolean,
): SnapbugConnectionState = when {
    receivedMessage -> SnapbugConnectionState.Disconnected
    roomNotFoundArmed -> SnapbugConnectionState.Error(
        message = "Room not found",
        reason = SnapbugConnectionError.RoomNotFound,
    )
    elapsedMs < REJECTION_WINDOW_MS -> SnapbugConnectionState.Error("Connection rejected")
    else -> SnapbugConnectionState.Disconnected
}

/**
 * Backoff decision after a close. A connection that never carried a message never reached
 * a peer — a dead room code, an offline desktop, a momentarily taken slot — and retries on
 * the growing backoff. How long it took says nothing (see [connectionStateAfterClose]): the
 * WebRTC attempt alone runs for seconds before it gives up, so a time window let every
 * failed attempt through as "a session that lived and dropped" and the device hammered an
 * empty room every ~5 s forever. The desktop talks first on every real session, so a
 * session that did carry a message and then dropped is reconnected at once.
 */
internal fun shouldBackOffAfterClose(receivedMessage: Boolean): Boolean = !receivedMessage
