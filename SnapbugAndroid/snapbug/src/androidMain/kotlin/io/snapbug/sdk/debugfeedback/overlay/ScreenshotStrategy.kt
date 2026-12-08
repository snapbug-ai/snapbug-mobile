package io.snapbug.sdk.debugfeedback.overlay

import android.app.Service

/**
 * Strategy for capturing a screenshot from the overlay bubble.
 *
 * SDK uses Activity-based capture (PixelCopy), while RecorderApp uses
 * MediaProjection + ImageReader.
 */
interface ScreenshotStrategy {
    suspend fun capture(service: Service): ScreenshotResult?
}

sealed interface ScreenshotResult {
    data class FilePath(val path: String, val taskId: String) : ScreenshotResult
    data class Bytes(val data: ByteArray) : ScreenshotResult
}
