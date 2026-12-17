package io.snapbug.recorder.capture

/**
 * A capture handed to the app from outside (bubble, broadcast extension). [capturedApp] is the
 * package of the app that was on screen, when the platform could tell.
 */
sealed interface IncomingCapture {
    val capturedApp: String?

    // Plain class: delivering the same bytes twice must count as two events.
    class Screenshot(val bytes: ByteArray, override val capturedApp: String? = null) : IncomingCapture
    data class Video(val path: String, override val capturedApp: String? = null) : IncomingCapture
}
