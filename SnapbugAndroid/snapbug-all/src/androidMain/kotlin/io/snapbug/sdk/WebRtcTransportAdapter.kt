package io.snapbug.sdk

import io.snapbug.sdk.client.WebRtcTransportBridge
import io.snapbug.sdk.transport.webrtc.TransportState
import io.snapbug.sdk.transport.webrtc.WebRtcTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Adapter that wraps [WebRtcTransport] into the
 * platform-agnostic [WebRtcTransportBridge] interface used by [SnapbugClient].
 */
internal class WebRtcTransportAdapter(
    private val transport: WebRtcTransport,
) : WebRtcTransportBridge {

    override val isConnected: Boolean
        get() = transport.state.value == TransportState.CONNECTED

    override val incomingMessages: Flow<String>
        get() = transport.incomingMessages

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) {
        transport.connect(relayHost, roomCode, token, identity)
    }

    override fun send(message: String): Boolean {
        return transport.send(message)
    }

    override fun sendBinary(bytes: ByteArray): Boolean {
        return transport.sendBinary(bytes)
    }

    override fun bufferedAmount(): Long {
        return transport.bufferedAmount()
    }

    override fun sendRelayText(text: String): Boolean {
        return transport.sendRelayText(text)
    }

    override fun sendRelayBinary(bytes: ByteArray): Boolean {
        return transport.sendRelayBinary(bytes)
    }

    override fun disconnect() {
        transport.disconnect()
    }

    override suspend fun awaitConnected(timeoutMs: Long): Boolean {
        if (transport.state.value == TransportState.CONNECTED) return true
        if (transport.state.value == TransportState.FAILED) return false

        return withTimeoutOrNull(timeoutMs) {
            transport.state.first { state ->
                state == TransportState.CONNECTED || state == TransportState.FAILED
            }
            transport.state.value == TransportState.CONNECTED
        } ?: false
    }
}
