package io.snapbug.sdk.bridge

/**
 * Listener for messages received from the Snapbug Desktop server.
 * Used by platform bridges (Flutter, React Native) to forward
 * server messages to the Dart/JS layer.
 */
fun interface SnapbugBridgeMessageListener {
    fun onMessageReceived(plugin: String, method: String, body: String)
}
