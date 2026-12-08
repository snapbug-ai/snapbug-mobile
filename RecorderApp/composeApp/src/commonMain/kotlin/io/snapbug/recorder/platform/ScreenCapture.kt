package io.snapbug.recorder.platform

/**
 * Platform-specific screen capture.
 * On Android: uses MediaProjection to capture any app's screen.
 * On iOS: captures the current app window (standalone app uses gallery import instead).
 */
expect class ScreenCapture {
    /**
     * Capture the current screen as JPEG bytes.
     * Returns null if capture fails or is not available.
     */
    suspend fun capture(): ByteArray?
}
