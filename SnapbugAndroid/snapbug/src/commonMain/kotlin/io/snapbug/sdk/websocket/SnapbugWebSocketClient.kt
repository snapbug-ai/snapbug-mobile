package io.snapbug.sdk.websocket

internal expect fun buildSnapbugWebSocketClient() : SnapbugWebSocketClient

interface SnapbugWebSocketClient {

    @Throws(Throwable::class)
    suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    )

    /**
     * Connect using a full WebSocket URL (e.g. relay URL).
     * Default implementation throws — platforms that support relay must override.
     */
    suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        throw UnsupportedOperationException("connectUrl not supported on this platform")
    }

    suspend fun sendPendingMessages()

    suspend fun sendMessage(message: String): Boolean

    /**
     * A text frame to the live socket only, with no fallback to the offline queue. It carries
     * [io.snapbug.sdk.core.SnapbugMessageSender.sendImmediate] (`packageOffer`/`packageEnd`
     * of a `.snapbug` package) and the header of a file sent via relay: a frame replayed from the
     * queue after a reconnect would arrive without its continuation (the binary frames or
     * a sender waiting for the response). `true` only if the frame was handed to a connected socket.
     */
    suspend fun sendMessageImmediate(message: String): Boolean = sendMessage(message)

    /**
     * Send a binary frame over the WebSocket (used for relay file uploads).
     * Returns true if sent successfully.
     */
    suspend fun sendBinaryMessage(data: ByteArray): Boolean = false

    /**
     * How many bytes were handed to the socket but have not yet gone out to the network. The sender
     * of package binary frames waits on it until the queue drops below the threshold. 0 means the platform
     * does not expose the queue size (there the suspended send itself provides backpressure).
     * There is no default implementation: each platform sets the value explicitly.
     */
    fun queuedBytes(): Long

    /**
     * Sends a binary frame of a `.snapbug` package to the live socket only, bypassing the offline queue.
     * false means there is no socket or it refused to send. There is no default implementation: a silent
     * `false` would quietly disable package delivery on a platform that forgot to implement it.
     */
    suspend fun sendBinaryFrame(bytes: ByteArray): Boolean

    suspend fun disconnect()
}

