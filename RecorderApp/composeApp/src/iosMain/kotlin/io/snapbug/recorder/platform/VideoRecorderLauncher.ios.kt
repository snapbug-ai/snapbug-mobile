package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.snapbug.sdk.debugfeedback.platform.ScreenRecorder
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

@Composable
actual fun rememberVideoRecorderLauncher(
    onRecordingStarted: () -> Unit,
): VideoRecorderLauncherState {
    return remember {
        VideoRecorderLauncherState(
            onStarted = onRecordingStarted,
        )
    }
}

actual class VideoRecorderLauncherState(
    private val onStarted: () -> Unit,
) {
    actual val isAvailable: Boolean = true
    private val recorder = ScreenRecorder()

    actual fun launch() {
        MainScope().launch {
            val started = recorder.start()
            if (started) onStarted()
        }
    }

    actual suspend fun stopAndGetPath(): String? {
        return recorder.stop()
    }

    actual fun cancel() {
        recorder.release()
    }
}
