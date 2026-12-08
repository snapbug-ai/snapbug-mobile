package io.snapbug.sdk.transport.webrtc

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
 * No-op implementation of [WebRtcTransport].
 * All methods are no-ops and do nothing.
 */
@Suppress("UNUSED_PARAMETER")
class WebRtcTransport(
    json: Json = Json { ignoreUnknownKeys = true },
) {
    private val _state = MutableStateFlow(TransportState.IDLE)
    val state: StateFlow<TransportState> = _state.asStateFlow()

    val incomingMessages: Flow<String> = emptyFlow()

    fun connect(relayHost: String, roomCode: String, token: String? = null, identity: String = "") {
        // no-op
    }

    fun send(message: String): Boolean {
        return false
    }

    fun bufferedAmount(): Long = 0L

    fun disconnect() {
        // no-op
    }
}
