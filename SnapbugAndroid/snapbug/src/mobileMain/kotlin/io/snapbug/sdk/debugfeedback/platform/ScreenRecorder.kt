package io.snapbug.sdk.debugfeedback.platform

import kotlinx.coroutines.flow.StateFlow

/**
 * Platform-specific screen recorder.
 * On Android: MediaProjection + MediaRecorder → MP4.
 * On iOS: ReplayKit + AVAssetWriter → MP4.
 */
expect class ScreenRecorder {
    val isRecording: StateFlow<Boolean>

    /**
     * Start recording. Returns true on success.
     */
    suspend fun start(): Boolean

    /**
     * Stop recording. Returns the output file path, or null on failure.
     */
    suspend fun stop(): String?

    /**
     * Release all resources.
     */
    fun release()
}
