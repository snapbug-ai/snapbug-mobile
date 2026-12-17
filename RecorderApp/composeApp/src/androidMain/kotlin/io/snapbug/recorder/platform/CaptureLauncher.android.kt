package io.snapbug.recorder.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.snapbug.recorder.overlay.RecorderBubbleService
import io.snapbug.sdk.debugfeedback.overlay.OverlayPermissionHelper
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.toast_overlay_launched

@Composable
actual fun rememberCaptureLauncher(): CaptureLauncher {
    val context = LocalContext.current
    val toastMessage = stringResource(Res.string.toast_overlay_launched)

    var overlayGranted by remember { mutableStateOf(OverlayPermissionHelper.canDrawOverlays(context)) }
    var notifGranted by remember { mutableStateOf(notificationsAllowed(context)) }
    var usageAccess by remember { mutableStateOf(CapturedAppDetector.hasAccess(context)) }

    // The user tapped Start without overlay permission; finish the start once they grant it.
    var pendingStart by remember { mutableStateOf(false) }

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

    // The bubble service cannot ask for the mic; without this prompt recordings ship mute.
    // A refusal is not fatal: recording proceeds without an audio track.
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> launchProjection() }

    val notificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifGranted = granted
        // Denied twice (or "don't ask again"): the system dialog never shows again.
        val activity = context as? Activity
        if (!granted && Build.VERSION.SDK_INT >= 33 && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    val requestMicThenProjection = {
        val micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (micGranted) launchProjection() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = OverlayPermissionHelper.canDrawOverlays(context)
                notifGranted = notificationsAllowed(context)
                usageAccess = CapturedAppDetector.hasAccess(context)
                if (pendingStart && overlayGranted) {
                    pendingStart = false
                    requestMicThenProjection()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return remember {
        CaptureLauncher(
            context = context,
            overlayGranted = { overlayGranted },
            notificationsState = { notifGranted },
            usageAccessState = { usageAccess },
            requestNotificationsPermission = {
                if (Build.VERSION.SDK_INT >= 33) notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            requestMicThenProjection = requestMicThenProjection,
            markPendingStart = { pendingStart = true },
        )
    }
}

private fun notificationsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

actual class CaptureLauncher(
    private val context: Context,
    private val overlayGranted: () -> Boolean,
    private val notificationsState: () -> Boolean,
    private val usageAccessState: () -> Boolean,
    private val requestNotificationsPermission: () -> Unit,
    private val requestMicThenProjection: () -> Unit,
    private val markPendingStart: () -> Unit,
) {
    actual val canDrawOverlays: Boolean get() = overlayGranted()

    actual val isRunning: Boolean get() = RecorderBubbleService.running

    actual fun stop() = RecorderBubbleService.stop(context)

    actual fun requestOverlayPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    actual val canNameCapturedApp: Boolean get() = usageAccessState()

    actual fun requestCapturedAppAccess() = CapturedAppDetector.openSettings(context)

    actual val notificationsGranted: Boolean get() = notificationsState()

    actual fun requestNotifications() = requestNotificationsPermission()

    actual fun launch(): Boolean {
        if (!canDrawOverlays) {
            markPendingStart()
            requestOverlayPermission()
            return true
        }
        requestMicThenProjection()
        return true
    }
}

@Composable
actual fun rememberLatestScreenshotPicker(
    onPicked: (ImageBitmap, ByteArray) -> Unit,
    onEmpty: () -> Unit,
    onDenied: () -> Unit,
): (() -> Unit)? = null
