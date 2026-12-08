package io.snapbug.sdk.network.core.model

import io.snapbug.sdk.utils.currentTimeMillis

class SnapbugWebSocketEvent(
    val websocketUrl: String,
    val event: Event,
    val size: Long = 0L,
    val message: String? = null,
    val error: Throwable? = null,
    val timeStamp: Long = currentTimeMillis(),
) {
    enum class Event {
        Closed,
        Closing,
        Error,
        ReceiveMessage,
        SendMessage,
        Open,
    }
}
