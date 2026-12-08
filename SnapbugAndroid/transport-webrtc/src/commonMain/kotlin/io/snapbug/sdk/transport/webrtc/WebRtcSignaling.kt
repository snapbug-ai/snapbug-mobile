package io.snapbug.sdk.transport.webrtc

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private sealed interface OutgoingRelayFrame {
    data class Text(val value: String) : OutgoingRelayFrame
    data class Binary(val value: ByteArray) : OutgoingRelayFrame
}

/** A desktop session joining or leaving the room, as the relay announces it (`_relay` control frames). */
internal enum class PeerEvent { JOINED, LEFT }

@Serializable
data class SignalingMsg(
    @SerialName("_webrtc_signaling")
    val webrtcSignaling: Boolean,
    val type: String,
    val sdp: String? = null,
    val candidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int? = null,
)

/**
 * Signaling channel for WebRTC negotiation via a Ktor WebSocket connection.
 *
 * Connects to `[ws|wss]://relayHost/relay/roomCode?role=mobile`
 * and exchanges `_webrtc_signaling` messages with the remote peer (Chrome Extension).
 */
internal class WebRtcSignaling(
    private val json: Json,
) {
    private val httpClient = HttpClient {
        install(WebSockets) {
            pingIntervalMillis = 30_000
        }
    }

    private val _messages = MutableSharedFlow<SignalingMsg>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages: Flow<SignalingMsg> = _messages.asSharedFlow()

    /**
     * Сообщения плагинов, пришедшие по relay WebSocket, а не по DataChannel. Десктоп, у
     * которого с этим устройством нет своего DataChannel, отвечает через relay (например,
     * `packageAck`); раньше такой текст здесь отбрасывался, и ответ терялся в режиме WebRTC.
     * Сюда уходит любой JSON-объект, кроме сигнальных (`_webrtc_signaling`) и управляющих
     * сообщений relay (`_relay`).
     */
    private val _relayMessages = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val relayMessages: SharedFlow<String> = _relayMessages.asSharedFlow()

    private val _peerConnected = MutableStateFlow(false)
    val peerConnected: StateFlow<Boolean> = _peerConnected.asStateFlow()

    /**
     * Every `peerConnected` / `peerDisconnected` frame, as an event — unlike [peerConnected],
     * which also drops to false when only OUR signaling socket ends. An established DataChannel
     * belongs to one desktop session: once the relay says that session left, or that a new one
     * joined (a restarted daemon replacing a ghost slot sends only the join), the channel is
     * stale and has to be negotiated again (SNA-79).
     */
    private val _peerEvents = MutableSharedFlow<PeerEvent>(extraBufferCapacity = 16)
    val peerEvents: SharedFlow<PeerEvent> = _peerEvents.asSharedFlow()

    /**
     * Whether the connected peer's room supports WebRTC, as advertised by the relay
     * in the `peerConnected` control message. `null` until a peer connects.
     * Defaults to `true` when the relay omits the flag (legacy relay) to preserve the
     * previous always-try-WebRTC behaviour.
     */
    private val _peerWebrtcCapable = MutableStateFlow<Boolean?>(null)
    val peerWebrtcCapable: StateFlow<Boolean?> = _peerWebrtcCapable.asStateFlow()

    /**
     * Flips once the signaling WebSocket is over — including a room the relay refused
     * (1008 "Room not found or full"), which it closes within milliseconds. Without this
     * the caller could only learn about the refusal by burning the whole connect timeout,
     * ten seconds of a blank screen per wrong guess.
     */
    private val _sessionEnded = MutableStateFlow(false)
    val sessionEnded: StateFlow<Boolean> = _sessionEnded.asStateFlow()

    private var session: WebRtcSignalingSession? = null
    private val pendingOutgoing = ArrayDeque<OutgoingRelayFrame>()

    /**
     * Connect to the signaling relay in [scope].
     * The WebSocket session runs as a child coroutine of the provided scope.
     *
     * [token] is optional and forward-compat only: the relay's mobile-join does
     * not require it today, so a null/blank token produces the same URL as
     * every previously published SDK version.
     */
    fun connect(relayHost: String, roomCode: String, scope: CoroutineScope, token: String? = null, identity: String = "") {
        if (session != null) return

        val scheme = if (relayHost.startsWith("localhost") || relayHost.startsWith("127.")) "ws" else "wss"
        val url = buildRelaySignalingUrl(scheme, relayHost, roomCode, token, identity)

        scope.launch {
            try {
                httpClient.webSocket(url) {
                    val outgoingFrames = Channel<OutgoingRelayFrame>(capacity = Channel.UNLIMITED)
                    attachSession(
                        object : WebRtcSignalingSession {
                            override fun sendText(text: String) {
                                val sent = outgoingFrames.trySend(OutgoingRelayFrame.Text(text))
                                if (!sent.isSuccess) {
                                    WebRtcLog.w(TAG, "Failed to enqueue signaling text frame")
                                }
                            }

                            override fun sendBinary(bytes: ByteArray) {
                                val sent = outgoingFrames.trySend(OutgoingRelayFrame.Binary(bytes))
                                if (!sent.isSuccess) {
                                    WebRtcLog.w(TAG, "Failed to enqueue signaling binary frame")
                                }
                            }

                            override fun close() {
                                outgoingFrames.close()
                                outgoing.trySend(
                                    Frame.Close(
                                        io.ktor.websocket.CloseReason(
                                            io.ktor.websocket.CloseReason.Codes.NORMAL,
                                            "Signaling done",
                                        )
                                    )
                                )
                            }
                        }
                    )
                    WebRtcLog.d(TAG, "Signaling connected to $url")

                    val senderJob = launch {
                        for (frame in outgoingFrames) {
                            runCatching {
                                when (frame) {
                                    is OutgoingRelayFrame.Text -> send(Frame.Text(frame.value))
                                    is OutgoingRelayFrame.Binary -> send(Frame.Binary(true, frame.value))
                                }
                            }.onFailure { error ->
                                WebRtcLog.w(TAG, "Failed to send signaling frame: ${error.message}")
                            }
                        }
                    }

                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val text = frame.readText()
                                try {
                                    handleIncomingText(text)
                                } catch (e: Exception) {
                                    WebRtcLog.w(TAG, "Failed to parse signaling message: ${e.message}")
                                }
                            }
                        }
                    } finally {
                        outgoingFrames.close()
                        senderJob.cancel()
                    }
                    WebRtcLog.d(TAG, "Signaling session closed")
                    markSessionEnded()
                }
            } catch (e: Exception) {
                WebRtcLog.e(TAG, "Signaling failure: ${e.message}")
                markSessionEnded()
            }
        }
    }

    fun send(msg: SignalingMsg) {
        val text = json.encodeToString(SignalingMsg.serializer(), msg)
        sendRawText(text)
    }

    fun sendRawText(text: String): Boolean {
        val currentSession = session
        if (currentSession == null) {
            if (pendingOutgoing.size < MAX_PENDING_FRAMES) {
                pendingOutgoing.addLast(OutgoingRelayFrame.Text(text))
            } else {
                WebRtcLog.w(TAG, "pendingOutgoing queue full ($MAX_PENDING_FRAMES), dropping text frame")
            }
            return false
        }
        currentSession.sendText(text)
        return true
    }

    fun sendRawBinary(bytes: ByteArray): Boolean {
        val currentSession = session
        if (currentSession == null) {
            if (pendingOutgoing.size < MAX_PENDING_FRAMES) {
                pendingOutgoing.addLast(OutgoingRelayFrame.Binary(bytes))
            } else {
                WebRtcLog.w(TAG, "pendingOutgoing queue full ($MAX_PENDING_FRAMES), dropping binary frame")
            }
            return false
        }
        currentSession.sendBinary(bytes)
        return true
    }

    fun disconnect() {
        pendingOutgoing.clear()
        _peerConnected.value = false
        val currentSession = session
        session = null
        currentSession?.close()
        // Close unconditionally: when the WSS handshake never completed (dead room,
        // relay unreachable) there is no session, but the client still owns an engine
        // with live threads. A new WebRtcSignaling is created per connect attempt, so
        // skipping this leaked one engine per retry cycle until the process wedged.
        httpClient.close()
    }

    internal val httpClientActiveForTest: Boolean
        get() = httpClient.isActive

    internal fun attachSessionForTest(session: WebRtcSignalingSession) {
        attachSession(session)
    }

    internal fun onRawTextForTest(text: String) {
        handleIncomingText(text)
    }

    internal fun markSessionEnded() {
        _peerConnected.value = false
        session = null
        _sessionEnded.value = true
    }

    private fun attachSession(session: WebRtcSignalingSession) {
        this.session = session
        while (pendingOutgoing.isNotEmpty()) {
            when (val frame = pendingOutgoing.removeFirst()) {
                is OutgoingRelayFrame.Text -> session.sendText(frame.value)
                is OutgoingRelayFrame.Binary -> session.sendBinary(frame.value)
            }
        }
    }

    private fun handleIncomingText(text: String) {
        if (text.contains("\"_relay\":\"peerConnected\"")) {
            // Capability must be set before peerConnected so collectors waiting on
            // peerConnected observe a fully-populated capability flag.
            _peerWebrtcCapable.value = parsePeerWebrtcCapable(text)
            _peerConnected.value = true
            _peerEvents.tryEmit(PeerEvent.JOINED)
            return
        }
        if (text.contains("\"_relay\":\"peerDisconnected\"")) {
            _peerConnected.value = false
            _peerWebrtcCapable.value = null
            _peerEvents.tryEmit(PeerEvent.LEFT)
            return
        }
        if (!text.contains("\"_webrtc_signaling\"")) {
            // Прочие управляющие сообщения relay (`_relay`) по-прежнему игнорируются.
            if (text.trimStart().startsWith("{") && !text.contains("\"_relay\"")) {
                if (!_relayMessages.tryEmit(text)) {
                    WebRtcLog.w(TAG, "relayMessages buffer full, dropping relay message")
                }
            }
            return
        }
        val msg = json.decodeFromString<SignalingMsg>(text)
        if (msg.webrtcSignaling) {
            _messages.tryEmit(msg)
        }
    }

    /**
     * Reads the optional `webrtc` boolean from a `peerConnected` control message.
     * Returns `true` when the flag is absent or unparseable, preserving the legacy
     * always-try-WebRTC behaviour against older relays.
     */
    private fun parsePeerWebrtcCapable(text: String): Boolean = try {
        json.parseToJsonElement(text).jsonObject["webrtc"]?.jsonPrimitive?.booleanOrNull ?: true
    } catch (e: Exception) {
        WebRtcLog.w(TAG, "Failed to parse webrtc capability: ${e.message}")
        true
    }

    companion object {
        private const val TAG = "WebRtcSignaling"
        private const val MAX_PENDING_FRAMES = 64
    }
}

internal interface WebRtcSignalingSession {
    fun sendText(text: String)
    fun sendBinary(bytes: ByteArray)
    fun close()
}

/**
 * Builds the relay signaling URL for a mobile-role connection.
 *
 * Mirrors `io.snapbug.sdk.client.buildRelayWsUrl` in the `snapbug` module
 * (duplicated rather than shared across the module boundary): a null/blank
 * [token] produces the same token-free URL as every previously published
 * SDK version — the relay's mobile-join does not require it today.
 */
internal fun buildRelaySignalingUrl(scheme: String, relayHost: String, roomCode: String, token: String?, identity: String = ""): String {
    // identity — `&device=…&app=…&name=…` from the SDK core, already URL-encoded (SNA-197).
    val base = "$scheme://$relayHost/relay/$roomCode?role=mobile$identity"
    val t = token?.trim()?.takeIf { it.isNotEmpty() } ?: return base
    return "$base&token=$t"
}
