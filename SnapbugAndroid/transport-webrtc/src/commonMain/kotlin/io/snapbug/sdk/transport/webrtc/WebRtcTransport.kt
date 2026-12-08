package io.snapbug.sdk.transport.webrtc

import com.shepeliev.webrtckmp.ContinualGatheringPolicy
import com.shepeliev.webrtckmp.DataChannel
import com.shepeliev.webrtckmp.DataChannelState
import com.shepeliev.webrtckmp.IceCandidate
import com.shepeliev.webrtckmp.IceConnectionState
import com.shepeliev.webrtckmp.IceServer
import com.shepeliev.webrtckmp.OfferAnswerOptions
import com.shepeliev.webrtckmp.PeerConnection
import com.shepeliev.webrtckmp.RtcConfiguration
import com.shepeliev.webrtckmp.SessionDescription
import com.shepeliev.webrtckmp.SessionDescriptionType
import com.shepeliev.webrtckmp.onIceCandidate
import com.shepeliev.webrtckmp.onIceConnectionStateChange
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Transport state for WebRTC DataChannel connection.
 */
enum class TransportState {
    IDLE,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    FAILED,
}

/**
 * WebRTC DataChannel transport for P2P communication with the Chrome Extension.
 *
 * Mobile is the **offerer**: it creates the DataChannel and SDP offer.
 * The Chrome Extension is the answerer.
 *
 * Fully multiplatform — uses `webrtc-kmp` for WebRTC and Ktor for signaling.
 */
class WebRtcTransport(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val _state = MutableStateFlow(TransportState.IDLE)
    val state: StateFlow<TransportState> = _state.asStateFlow()

    /** Сообщения DataChannel и relay WS ([WebRtcSignaling.relayMessages]) одним потоком. */
    private val _incomingMessages = MutableSharedFlow<String>(
        extraBufferCapacity = 256,
    )
    val incomingMessages: Flow<String> = _incomingMessages.asSharedFlow()

    // Single long-lived client for fetching TURN credentials. Intentionally
    // outlives disconnect() (the transport instance is reused across connects);
    // it is not closed in disconnect() to avoid paying engine setup per connect.
    private val turnHttpClient: HttpClient = HttpClient()

    private var scope: CoroutineScope? = null
    private var signaling: WebRtcSignaling? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null

    private val pendingIceCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false

    /**
     * Connect to a remote peer via WebRTC DataChannel.
     *
     * @param relayHost The relay server host (e.g. "relay.snapbug.ai")
     * @param roomCode The room code for signaling
     * @param token Optional auth token. The relay's mobile-join does not require it and
     *              is not expected to; it is sent to the TURN endpoint, which accepts
     *              either a token or [roomCode] as proof of an in-flight pairing.
     */
    fun connect(relayHost: String, roomCode: String, token: String? = null, identity: String = "") {
        if (_state.value == TransportState.CONNECTING || _state.value == TransportState.CONNECTED) {
            WebRtcLog.w(TAG, "Already connecting or connected, ignoring connect()")
            return
        }

        _state.value = TransportState.CONNECTING

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = newScope

        newScope.launch {
            val turnServers = fetchTurnIceServers(turnHttpClient, relayHost, roomCode, token, json)
            // disconnect() may have cancelled this scope while the fetch was in
            // flight — bail before allocating native resources that nothing would
            // close.
            if (!isActive) return@launch

            // 1. Create PeerConnection with STUN + (optional) TURN ICE servers
            val pc = PeerConnection(
                rtcConfiguration = RtcConfiguration(
                    iceServers = listOf(
                        IceServer(urls = listOf("stun:stun.l.google.com:19302")),
                        IceServer(urls = listOf("stun:stun1.l.google.com:19302")),
                    ) + turnServers,
                    continualGatheringPolicy = ContinualGatheringPolicy.GatherContinually,
                )
            )
            // PeerConnection(...) is synchronous; if cancellation landed between
            // the isActive check above and now, close the orphan and bail.
            if (!isActive) {
                pc.close()
                return@launch
            }
            peerConnection = pc

            // 2. Create DataChannel (mobile is offerer)
            val dc = pc.createDataChannel(label = "snapbug", ordered = true) ?: run {
                WebRtcLog.e(TAG, "Failed to create DataChannel")
                _state.value = TransportState.FAILED
                return@launch
            }
            dataChannel = dc

            // 3. Observe DataChannel open/close/message events
            newScope.launch {
                dc.onOpen.collect {
                    WebRtcLog.d(TAG, "DataChannel OPEN")
                    _state.value = TransportState.CONNECTED
                }
            }
            // CLOSING наступает раньше CLOSED: писать в канал уже нельзя (см. openDataChannel),
            // переподключение начинаем сразу, не дожидаясь конца SCTP-закрытия.
            newScope.launch {
                dc.onClosing.collect {
                    WebRtcLog.d(TAG, "DataChannel CLOSING")
                    if (_state.value == TransportState.CONNECTED) {
                        _state.value = TransportState.DISCONNECTED
                    }
                }
            }
            newScope.launch {
                dc.onClose.collect {
                    WebRtcLog.d(TAG, "DataChannel CLOSED")
                    if (_state.value == TransportState.CONNECTED) {
                        _state.value = TransportState.DISCONNECTED
                    }
                }
            }
            newScope.launch {
                dc.onMessage.collect { bytes ->
                    val text = bytes.decodeToString()
                    _incomingMessages.tryEmit(text)
                }
            }

            // 4. Observe ICE connection state changes
            newScope.launch {
                pc.onIceConnectionStateChange.collect { iceState ->
                    WebRtcLog.d(TAG, "ICE connection state: $iceState")
                    when (iceState) {
                        IceConnectionState.Failed -> {
                            _state.value = TransportState.FAILED
                        }
                        IceConnectionState.Disconnected -> {
                            if (_state.value == TransportState.CONNECTED) {
                                _state.value = TransportState.DISCONNECTED
                            }
                        }
                        else -> {}
                    }
                }
            }

            // 5. Observe local ICE candidates and send via signaling
            newScope.launch {
                pc.onIceCandidate.collect { candidate ->
                    WebRtcLog.d(TAG, "Local ICE candidate: ${candidate.sdpMid}")
                    signaling?.send(
                        SignalingMsg(
                            webrtcSignaling = true,
                            type = "ice",
                            candidate = candidate.candidate,
                            sdpMid = candidate.sdpMid,
                            sdpMLineIndex = candidate.sdpMLineIndex,
                        )
                    )
                }
            }

            // 6. Connect signaling
            val sig = WebRtcSignaling(json)
            signaling = sig

            newScope.launch {
                sig.messages.collect { msg ->
                    handleSignalingMessage(msg)
                }
            }

            // The desktop on the other end of the channel went away or was replaced (daemon
            // restart). Its answerer died with it, but a DataChannel whose far end vanished
            // without an SCTP close keeps reporting OPEN for minutes — the SDK showed
            // "connected" into nothing and never offered again to the new answerer (SNA-79).
            newScope.launch(start = CoroutineStart.UNDISPATCHED) {
                sig.peerEvents.collect { event ->
                    val next = transportStateAfterPeerEvent(_state.value, event)
                    if (next != _state.value) {
                        WebRtcLog.d(TAG, "Desktop peer $event while ${_state.value} — dropping the channel")
                        _state.value = next
                    }
                }
            }

            // Ответы десктопа по relay WS (например, `packageAck`, когда у десктопа нет своего
            // DataChannel) идут в тот же incomingMessages, что и сообщения DataChannel.
            // UNDISPATCHED: подписка оформлена до connect, первое сообщение не проскочит мимо.
            newScope.launch(start = CoroutineStart.UNDISPATCHED) {
                sig.relayMessages.collect { text ->
                    if (!_incomingMessages.tryEmit(text)) {
                        WebRtcLog.w(TAG, "incomingMessages buffer full, dropping relay message")
                    }
                }
            }

            sig.connect(relayHost, roomCode, newScope, token, identity)

            // A relay that refuses the room (wrong code, wrong environment, room full)
            // closes the signaling socket at once. Report the failure the moment that
            // happens instead of waiting out the caller's connect timeout.
            newScope.launch {
                sig.sessionEnded.filter { ended -> ended }.first()
                val next = transportStateAfterSignalingEnd(_state.value)
                if (next != _state.value) {
                    WebRtcLog.d(TAG, "Signaling ended before the channel opened")
                    _state.value = next
                }
            }

            // 7. Create SDP offer and set local description
            newScope.launch {
                try {
                    sig.peerConnected
                        .filter { connected -> connected }
                        .first()

                    // The relay advertises whether this room's peer can do WebRTC.
                    // A WS-only peer (e.g. the daemon) never answers the offer, so bail
                    // immediately instead of blocking the caller's connect timeout.
                    if (sig.peerWebrtcCapable.value == false) {
                        WebRtcLog.d(TAG, "Peer is not WebRTC-capable, aborting WebRTC negotiation")
                        _state.value = TransportState.FAILED
                        return@launch
                    }

                    val offer = pc.createOffer(OfferAnswerOptions())
                    pc.setLocalDescription(offer)
                    WebRtcLog.d(TAG, "SDP offer created and set as local description")

                    sig.send(
                        SignalingMsg(
                            webrtcSignaling = true,
                            type = "offer",
                            sdp = offer.sdp,
                        )
                    )
                } catch (e: CancellationException) {
                    // disconnect() cancelled this attempt and already set the state. A FAILED
                    // written here would land on top of the next attempt's CONNECTING —
                    // callers run disconnect() then connect() back to back — and that
                    // attempt would give up before it started.
                    throw e
                } catch (e: Exception) {
                    WebRtcLog.e(TAG, "Failed to create offer: ${e.message}")
                    _state.value = TransportState.FAILED
                }
            }
        }
    }

    private suspend fun handleSignalingMessage(msg: SignalingMsg) {
        val pc = peerConnection ?: return

        when (msg.type) {
            "answer" -> {
                val sdp = msg.sdp ?: return
                WebRtcLog.d(TAG, "Received SDP answer")
                try {
                    pc.setRemoteDescription(
                        SessionDescription(
                            type = SessionDescriptionType.Answer,
                            sdp = sdp,
                        )
                    )
                    remoteDescriptionSet = true

                    // Flush any pending ICE candidates
                    val pending = pendingIceCandidates.toList()
                    pendingIceCandidates.clear()
                    pending.forEach { candidate ->
                        try {
                            pc.addIceCandidate(candidate)
                        } catch (e: Exception) {
                            WebRtcLog.w(TAG, "Failed to add pending ICE candidate: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    WebRtcLog.e(TAG, "Failed to set remote description: ${e.message}")
                }
            }

            "ice" -> {
                val candidateStr = msg.candidate ?: return
                val sdpMid = msg.sdpMid ?: return
                val sdpMLineIndex = msg.sdpMLineIndex ?: return
                val iceCandidate = IceCandidate(
                    sdpMid = sdpMid,
                    sdpMLineIndex = sdpMLineIndex,
                    candidate = candidateStr,
                )

                if (remoteDescriptionSet) {
                    try {
                        pc.addIceCandidate(iceCandidate)
                    } catch (e: Exception) {
                        WebRtcLog.w(TAG, "Failed to add ICE candidate: ${e.message}")
                    }
                } else {
                    if (pendingIceCandidates.size < MAX_PENDING_ICE_CANDIDATES) {
                        pendingIceCandidates.add(iceCandidate)
                    } else {
                        WebRtcLog.w(TAG, "pendingIceCandidates full ($MAX_PENDING_ICE_CANDIDATES), dropping candidate")
                    }
                }
            }
        }
    }

    /**
     * Send a text message over the DataChannel.
     * @return true if sent successfully, false otherwise.
     */
    fun send(message: String): Boolean {
        val dc = openDataChannel() ?: return false
        return try {
            dc.send(message.encodeToByteArray())
        } catch (e: Exception) {
            WebRtcLog.w(TAG, "Failed to send message: ${e.message}")
            false
        }
    }

    fun sendBinary(bytes: ByteArray): Boolean {
        val dc = openDataChannel() ?: return false
        return try {
            dc.send(bytes)
        } catch (e: Exception) {
            WebRtcLog.w(TAG, "Failed to send binary message: ${e.message}")
            false
        }
    }

    /**
     * Байты, поставленные в DataChannel, но ещё не отправленные (`bufferedAmount`).
     * 0 — канала нет. Нужен для backpressure при отправке пакета чанками.
     */
    fun bufferedAmount(): Long {
        val dc = openDataChannel() ?: return 0L
        return try {
            dc.bufferedAmount
        } catch (e: Exception) {
            WebRtcLog.w(TAG, "Failed to read bufferedAmount: ${e.message}")
            0L
        }
    }

    /**
     * Канал, в который ещё можно писать. На Android webrtc-kmp сам делает `dispose()`
     * нативного канала, как только тот перешёл в CLOSED (поток сигналинга), — `send` в
     * такой канал падает SIGSEGV в `DataChannel.nativeSend`, а не исключением. CLOSING
     * всегда наступает раньше CLOSED, поэтому пишем только в OPEN. На уже освобождённом
     * канале `readyState` бросает IllegalStateException — это тоже «писать нельзя».
     */
    private fun openDataChannel(): DataChannel? {
        val dc = dataChannel ?: return null
        val open = try {
            dc.readyState == DataChannelState.Open
        } catch (e: Exception) {
            false
        }
        return dc.takeIf { open }
    }

    fun sendRelayText(text: String): Boolean {
        return signaling?.sendRawText(text) == true
    }

    fun sendRelayBinary(bytes: ByteArray): Boolean {
        return signaling?.sendRawBinary(bytes) == true
    }

    /**
     * Disconnect and clean up all WebRTC resources.
     */
    fun disconnect() {
        val currentSignaling = signaling
        signaling = null
        runCatching {
            currentSignaling?.disconnect()
        }.onFailure { error ->
            WebRtcLog.w(TAG, "Failed to disconnect signaling cleanly: ${error.message}")
        }

        val currentDataChannel = dataChannel
        dataChannel = null
        runCatching {
            currentDataChannel?.close()
        }.onFailure { error ->
            WebRtcLog.w(TAG, "Failed to close DataChannel cleanly: ${error.message}")
        }

        val currentPeerConnection = peerConnection
        peerConnection = null
        runCatching {
            currentPeerConnection?.close()
        }.onFailure { error ->
            WebRtcLog.w(TAG, "Failed to close PeerConnection cleanly: ${error.message}")
        }

        pendingIceCandidates.clear()
        remoteDescriptionSet = false

        val currentScope = scope
        scope = null
        runCatching {
            currentScope?.cancel()
        }

        _state.value = TransportState.DISCONNECTED
    }

    companion object {
        private const val TAG = "WebRtcTransport"
        private const val MAX_PENDING_ICE_CANDIDATES = 100
    }
}

/**
 * What a transport state becomes when signaling ends. An established DataChannel outlives
 * its signaling session and must be left alone; anything else was still negotiating, so the
 * end of signaling is the end of the attempt.
 */
internal fun transportStateAfterSignalingEnd(current: TransportState): TransportState =
    if (current == TransportState.CONNECTED) current else TransportState.FAILED

/**
 * What a transport state becomes when the relay reports the desktop peer joining or leaving.
 * An open channel is bound to the desktop session it was negotiated with, so any change of that
 * session makes it stale (DISCONNECTED → the SDK reconnects and offers again). A negotiation in
 * flight dies with a leaving desktop; a joining one is the normal start of negotiation.
 */
internal fun transportStateAfterPeerEvent(current: TransportState, event: PeerEvent): TransportState = when {
    current == TransportState.CONNECTED -> TransportState.DISCONNECTED
    current == TransportState.CONNECTING && event == PeerEvent.LEFT -> TransportState.FAILED
    else -> current
}
