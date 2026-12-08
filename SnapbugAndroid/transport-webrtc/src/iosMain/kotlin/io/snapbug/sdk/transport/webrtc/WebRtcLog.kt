@file:OptIn(kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.transport.webrtc

import platform.Foundation.NSLog

internal actual object WebRtcLog {
    actual fun d(tag: String, message: String) {
        NSLog("D/$tag: $message")
    }

    actual fun w(tag: String, message: String) {
        NSLog("W/$tag: $message")
    }

    actual fun e(tag: String, message: String) {
        NSLog("E/$tag: $message")
    }
}
