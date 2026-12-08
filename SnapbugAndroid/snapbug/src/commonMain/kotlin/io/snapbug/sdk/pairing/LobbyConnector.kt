package io.snapbug.sdk.pairing

import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class LobbyIdentity(
    val deviceId: String, val deviceName: String, val appName: String, val appId: String, val platform: String,
)

internal sealed interface LobbyState {
    data object Waiting : LobbyState
    data class Bound(val room: String) : LobbyState
}

/**
 * Where the phone stands with its project's lobby, for UI: [CONNECTING] before the first answer,
 * [OFFLINE] while no lobby host answers (no network, server down), [WAITING] — the team sees the
 * phone but no desktop has taken it, [BOUND] — a desktop assigned a room.
 */
internal enum class LobbyPresence { CONNECTING, OFFLINE, WAITING, BOUND }

private val ROOM = Regex("^\\d{6}$")

internal fun parseLobbyState(text: String): LobbyState? = runCatching {
    val o = Json.parseToJsonElement(text) as JsonObject
    when (o["state"]?.jsonPrimitive?.content) {
        "waiting" -> LobbyState.Waiting
        "bound" -> o["room"]?.jsonPrimitive?.content?.takeIf { ROOM.matches(it) }?.let { LobbyState.Bound(it) }
        else -> null
    }
}.getOrNull()

private fun enc(s: String): String = buildString {
    s.encodeToByteArray().forEach { b ->
        val c = b.toInt().toChar()
        if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c)
        else append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
    }
}

internal fun buildLobbyUrl(host: String, key: String, id: LobbyIdentity): String {
    val scheme = if (host.startsWith("localhost") || host.startsWith("127.")) "ws" else "wss"
    return "$scheme://$host/lobby?role=mobile&key=${enc(key)}&deviceId=${enc(id.deviceId)}" +
        "&deviceName=${enc(id.deviceName)}&appName=${enc(id.appName)}&appId=${enc(id.appId)}&platform=${enc(id.platform)}"
}

/**
 * Keeps the phone in its project's lobby (spec 2026-11-24-org-key-auto-pairing) and reports the
 * room a desktop assigned. A close before any state = this host doesn't know the key → next
 * candidate (the key lives in exactly one environment's DB); a host that answered is pinned.
 */
internal class LobbyConnector(
    private val projectKey: String,
    private val identity: LobbyIdentity,
    private val hosts: List<String>,
    private val socketFactory: () -> SnapbugWebSocketClient,
    private val onBound: (host: String, room: String) -> Unit,
    /** The desktop released this phone: `waiting` after a `bound` seen in this process. */
    private val onWaiting: () -> Unit = {},
    /** Every presence change, see [LobbyPresence]; repeats are the caller's to fold. */
    private val onPresence: (LobbyPresence) -> Unit = {},
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun run() {
        var hostIndex = 0
        var pinned = false
        var lastRoom: String? = null
        var backoff = 3_000L
        while (true) {
            val host = hosts[hostIndex]
            val socket = socketFactory()
            val closed = CompletableDeferred<Unit>()
            var answered = false
            runCatching {
                socket.connectUrl(
                    url = buildLobbyUrl(host, projectKey, identity),
                    onMessageReceived = { text ->
                        when (val s = parseLobbyState(text)) {
                            is LobbyState.Bound -> {
                                answered = true
                                onPresence(LobbyPresence.BOUND)
                                if (s.room != lastRoom) { lastRoom = s.room; onBound(host, s.room) }
                            }
                            LobbyState.Waiting -> {
                                answered = true
                                onPresence(LobbyPresence.WAITING)
                                if (lastRoom != null) { lastRoom = null; onWaiting() }
                            }
                            null -> {}
                        }
                    },
                    onClosed = { closed.complete(Unit) },
                )
                closed.await()
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            runCatching { socket.disconnect() }
            if (answered) { pinned = true; backoff = 3_000L }
            if (!pinned && !answered) {
                hostIndex = (hostIndex + 1) % hosts.size
                // Only a full round without an answer is "offline": the next host may still know the key.
                if (hostIndex == 0) onPresence(LobbyPresence.OFFLINE)
                if (hostIndex == 0) pause(backoff.also { backoff = (it * 2).coerceAtMost(60_000L) })
            } else {
                onPresence(LobbyPresence.OFFLINE)
                pause(backoff.also { if (!answered) backoff = (it * 2).coerceAtMost(60_000L) })
            }
        }
    }
}

/**
 * Applies lobby events to the SDK's relay pairing. Precedence rule: a MANUAL pairing (QR scan,
 * typed code, `snapbug://connect` deeplink, public `Snapbug.updateRelay`) always wins — while one
 * exists, `bound` is ignored, also after an app restart (the source is persisted with the
 * pairing; JSON from before the lobby has no source and counts as manual).
 *
 * The lobby regains control only when the manual pairing is gone: `Snapbug.updateRelay(null, null)`
 * calls [onManualCleared], which applies the latest assignment at once (the connector reports a
 * room only when it changes, so it would not repeat it). A refused manual room (RoomNotFound)
 * only raises a toast and keeps the pairing, so it does not hand the phone over.
 *
 * [update] must record its pairing as [PairingSource.LOBBY]; `(null, null)` clears it.
 */
internal class LobbyPairingSync(
    private val current: () -> PairingState?,
    private val update: (relayHost: String?, roomCode: String?) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** Latest `bound` seen in this process, applied or not; null after a release. */
    @kotlin.concurrent.Volatile
    private var lastBound: Pair<String, String>? = null
    private var loggedManual = false

    fun onBound(host: String, room: String) {
        lastBound = host to room
        val now = current()
        if (now?.source == PairingSource.MANUAL) {
            if (!loggedManual) { loggedManual = true; log("Lobby: room $room ignored — manual pairing ${now.roomCode} has priority") }
            return
        }
        loggedManual = false
        if (now?.relayHost != host || now.roomCode != room) update(host, room)
    }

    /** The desktop released this phone: drop the pairing only if the lobby made it. */
    fun onWaiting() {
        val released = lastBound?.second ?: return
        lastBound = null
        val now = current() ?: return
        if (now.source == PairingSource.LOBBY && now.roomCode == released) update(null, null)
    }

    /** A manual pairing was just dropped: the lobby's current assignment takes over. */
    fun onManualCleared() {
        val (host, room) = lastBound ?: return
        if (current() == null) { loggedManual = false; update(host, room) }
    }
}
