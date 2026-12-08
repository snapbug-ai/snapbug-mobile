package io.snapbug.recorder.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.snapbug.sdk.debugfeedback.overlay.OverlayPermissionHelper
import io.snapbug.recorder.overlay.RecorderBubbleService
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.toast_overlay_launched

@Composable
actual fun rememberOverlayLauncher(): OverlayLauncherState {
    val context = LocalContext.current
    val toastMessage = stringResource(Res.string.toast_overlay_launched)

    // Track whether we're waiting for overlay permission to return
    var pendingOverlayPermission by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            RecorderBubbleService.pendingProjectionResultCode = result.resultCode
            RecorderBubbleService.pendingProjectionData = result.data
            RecorderBubbleService.pendingToastMessage = toastMessage
            RecorderBubbleService.start(context)
        }
    }

    val launchProjection = {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    // The bubble records screen *and* mic, but it is a Service and cannot ask for anything.
    // Without this prompt the MediaRecorder silently skips the audio source and every
    // recording ships mute — so the mic is requested here, on the way to the projection
    // consent dialog. A refusal is not fatal: recording proceeds without an audio track.
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> launchProjection() }

    val requestMicThenProjection = {
        val micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (micGranted) launchProjection() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // When user returns from overlay permission settings, auto-continue
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingOverlayPermission) {
                pendingOverlayPermission = false
                if (OverlayPermissionHelper.canDrawOverlays(context)) {
                    // Permission granted — mic prompt, then MediaProjection
                    requestMicThenProjection()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return remember {
        OverlayLauncherState(
            context = context,
            requestMediaProjection = requestMicThenProjection,
            onRequestOverlayPermission = { pendingOverlayPermission = true },
        )
    }
}

actual class OverlayLauncherState(
    private val context: Context,
    private val requestMediaProjection: () -> Unit,
    private val onRequestOverlayPermission: () -> Unit,
) {
    actual val isAvailable: Boolean = true
    actual val hasPermission: Boolean get() = OverlayPermissionHelper.canDrawOverlays(context)

    actual fun launch() {
        if (!OverlayPermissionHelper.canDrawOverlays(context)) {
            onRequestOverlayPermission()
            OverlayPermissionHelper.requestOverlayPermission(context)
            return
        }
        // Overlay permission granted — request MediaProjection directly
        requestMediaProjection()
    }
}
