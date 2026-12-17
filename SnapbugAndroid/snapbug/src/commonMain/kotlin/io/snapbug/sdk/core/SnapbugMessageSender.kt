package io.snapbug.sdk.core

interface SnapbugMessageSender {

   suspend fun send(
        plugin: String,
        method: String,
        body: String,
    )

    /**
     * Sends bypassing the offline queue: if the transport cannot deliver the message right now,
     * it throws instead of deferring until reconnect. This is for messages that only
     * make sense live: `packageOffer`/`packageEnd` of a `.snapbug` package transfer (an offer
     * replayed from the queue after a reconnect would start a transfer nobody is
     * running anymore) and saved crashes (they are deleted from disk only after a real send).
     */
    suspend fun sendImmediate(
        plugin: String,
        method: String,
        body: String,
    ) = send(plugin, method, body)

    suspend fun sendPendingMessages()

}