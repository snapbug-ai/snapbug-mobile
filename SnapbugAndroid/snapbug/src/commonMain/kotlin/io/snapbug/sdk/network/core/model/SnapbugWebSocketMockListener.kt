package io.snapbug.sdk.network.core.model

interface SnapbugWebSocketMockListener {
    fun onMessage(message: String)
}
