package io.snapbug.sdk.core

/**
 * Sends a ready binary frame over the active transport (DataChannel or WebSocket),
 * taking channel buffer fill into account. The offline queue is not used: a frame
 * sent after a reconnect would be detached from its transfer.
 */
internal interface SnapbugBinarySender {
    /** false means the channel did not accept the frame (no connection, send refused, or the buffer did not drain in time). */
    suspend fun sendBinaryFrame(bytes: ByteArray): Boolean

    /**
     * Generation of the active transport: changes on every switch (DataChannel opened or
     * closed, WebSocket reconnected or closed). A transfer started in one generation
     * cannot continue in another: the desktop sees the new connection as a different source and
     * will not attach its chunks to the current transfer.
     */
    fun transportEpoch(): Long
}
