package io.snapbug.sdk.client

import kotlinx.coroutines.flow.Flow

/**
 * Platform-agnostic bridge for WebRTC DataChannel transport.
 *
 * The real implementation lives in `transport-webrtc` (Android-only).
 * An adapter wrapping [io.snapbug.sdk.transport.webrtc.WebRtcTransport]
 * is provided in `snapbug-all` androidMain.
 *
 * When `null` is passed to [SnapbugClient], WebRTC is not attempted
 * and the SDK falls back to the regular WebSocket transport.
 */
interface WebRtcTransportBridge {

    /** Whether the data channel is currently open and usable. */
    val isConnected: Boolean

    /** Messages received from the remote peer. */
    val incomingMessages: Flow<String>

    /**
     * Initiate a WebRTC connection via the signaling relay.
     *
     * @param relayHost Relay server host (e.g. `"relay.snapbug.ai"`)
     * @param roomCode  Room code for signaling
     * @param token     Optional auth token forwarded to the relay's mobile-join
     *                  (forward-compat only — the relay does not require it today).
     * @param identity  `&device=…&app=…&name=…` the signaling join names the installation with (SNA-197);
     *                  the same as on the relay WebSocket, so both hold the one mobile slot as one device.
     */
    fun connect(relayHost: String, roomCode: String, token: String? = null, identity: String = "")

    /**
     * Send a text message over the DataChannel.
     * @return `true` if sent successfully.
     */
    fun send(message: String): Boolean

    /**
     * Send a binary frame over the DataChannel.
     * @return `true` if sent successfully.
     */
    fun sendBinary(bytes: ByteArray): Boolean

    /**
     * How many bytes are waiting to be sent in the DataChannel buffer (`bufferedAmount`). The
     * sender of the package's binary frames uses it for backpressure. 0 means there is no channel
     * or the implementation does not report the buffer size.
     *
     * There is deliberately no default implementation: each implementation must explicitly
     * decide what it returns; a silent 0 would turn off backpressure unnoticed.
     */
    fun bufferedAmount(): Long

    /**
     * Send a raw text frame over the active relay signaling session.
     * Used for relay-side file upload headers while WebRTC is active.
     */
    fun sendRelayText(text: String): Boolean

    /**
     * Send a raw binary frame over the active relay signaling session.
     * Used for relay-side file payloads while WebRTC is active.
     */
    fun sendRelayBinary(bytes: ByteArray): Boolean

    /** Disconnect and release all WebRTC resources. */
    fun disconnect()

    /**
     * Suspend until the transport reaches CONNECTED or FAILED state,
     * or [timeoutMs] elapses.
     *
     * @return `true` if connected within the timeout.
     */
    suspend fun awaitConnected(timeoutMs: Long = 10_000): Boolean
}
