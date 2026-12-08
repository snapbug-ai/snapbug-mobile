package io.snapbug.sdk.bridge

/**
 * No-op twin of the bridge message listener.
 *
 * The interface has to exist here even though nothing ever calls it: the Flutter and
 * React Native wrappers compile their release variant against this artifact, and
 * without it they cannot be built in release at all.
 */
fun interface SnapbugBridgeMessageListener {
    fun onMessageReceived(plugin: String, method: String, body: String)
}
