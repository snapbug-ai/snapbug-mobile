package io.snapbug.sdk.bridge

/**
 * Listener for connection state changes.
 * Used by platform bridges (Flutter, React Native) to notify
 * the Dart/JS layer when the SDK connects to the Desktop server.
 */
fun interface SnapbugBridgeConnectionListener {
    fun onConnected()
}
