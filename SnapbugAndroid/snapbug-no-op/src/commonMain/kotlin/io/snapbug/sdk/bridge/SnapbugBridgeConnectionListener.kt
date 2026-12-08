package io.snapbug.sdk.bridge

/**
 * No-op twin of the bridge connection listener. See
 * [SnapbugBridgeMessageListener] for why it exists.
 */
fun interface SnapbugBridgeConnectionListener {
    fun onConnected()
}
