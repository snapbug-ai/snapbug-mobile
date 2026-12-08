package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable

/**
 * Platform-specific video recorder launcher.
 * On Android: requests MediaProjection, starts recording.
 * On iOS: uses ReplayKit.
 */
@Composable
expect fun rememberVideoRecorderLauncher(
    onRecordingStarted: () -> Unit,
): VideoRecorderLauncherState

expect class VideoRecorderLauncherState {
    val isAvailable: Boolean
    fun launch()
    suspend fun stopAndGetPath(): String?
    fun cancel()
}
