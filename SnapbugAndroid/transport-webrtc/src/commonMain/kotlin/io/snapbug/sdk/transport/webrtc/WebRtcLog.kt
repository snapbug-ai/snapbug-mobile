package io.snapbug.sdk.transport.webrtc

/**
 * Minimal multiplatform logger for WebRTC transport.
 * On Android delegates to android.util.Log, elsewhere to println.
 */
internal expect object WebRtcLog {
    fun d(tag: String, message: String)
    fun w(tag: String, message: String)
    fun e(tag: String, message: String)
}
