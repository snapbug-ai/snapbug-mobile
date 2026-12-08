package io.snapbug.recorder.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.snapbug.recorder.video.RecordingForegroundService

@Composable
actual fun rememberVideoRecorderLauncher(
    onRecordingStarted: () -> Unit,
): VideoRecorderLauncherState {
    val context = LocalContext.current
    val state = remember { VideoRecorderLauncherState(context) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            RecordingForegroundService.pendingResultCode = result.resultCode
            RecordingForegroundService.pendingResultData = result.data
            RecordingForegroundService.start(context)
            onRecordingStarted()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    state.launchProjectionRequest = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
    }

    return state
}

actual class VideoRecorderLauncherState(private val context: Context) {
    actual val isAvailable: Boolean = true
    internal var launchProjectionRequest: (() -> Unit)? = null

    actual fun launch() {
        launchProjectionRequest?.invoke()
    }

    actual suspend fun stopAndGetPath(): String? {
        RecordingForegroundService.currentRecorder?.stop()
        RecordingForegroundService.stop(context)
        return RecordingForegroundService.currentOutputPath
    }

    actual fun cancel() {
        RecordingForegroundService.currentRecorder?.release()
        RecordingForegroundService.currentRecorder = null
        RecordingForegroundService.stop(context)
    }
}
