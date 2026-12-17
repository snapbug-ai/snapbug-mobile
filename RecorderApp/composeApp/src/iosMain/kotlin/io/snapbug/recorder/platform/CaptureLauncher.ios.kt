@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSPredicate
import platform.Foundation.NSSortDescriptor
import platform.Photos.PHAsset
import platform.Photos.PHAssetMediaSubtypePhotoScreenshot
import platform.Photos.PHAssetMediaTypeImage
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHAuthorizationStatusDenied
import platform.Photos.PHAuthorizationStatusRestricted
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHFetchOptions
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsVersionCurrent
import platform.Photos.PHPhotoLibrary
import platform.ReplayKit.RPSystemBroadcastPickerView
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIButton
import platform.UIKit.UIControlEventAllTouchEvents
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import io.snapbug.sdk.SnapbugLogger

internal const val BROADCAST_EXTENSION_ID = "io.snapbug.recorder.BroadcastExtension"

@Composable
actual fun rememberCaptureLauncher(): CaptureLauncher {
    val launcher = remember { CaptureLauncher() }
    DisposableEffect(launcher) {
        // Re-read the authorization after the user returns from Settings.
        val token = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> launcher.refreshNotifications() }
        onDispose {
            NSNotificationCenter.defaultCenter.removeObserver(token)
            launcher.dispose()
        }
    }
    return launcher
}

actual class CaptureLauncher {
    actual val canDrawOverlays: Boolean = true
    actual val isRunning: Boolean = false
    actual fun stop() = Unit
    actual fun requestOverlayPermission() = Unit
    actual val canNameCapturedApp: Boolean = true
    actual fun requestCapturedAppAccess() = Unit

    private var granted by mutableStateOf(false)
    private var denied by mutableStateOf(false)
    actual val notificationsGranted: Boolean get() = granted

    init {
        refreshNotifications()
    }

    internal fun refreshNotifications() {
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { s ->
            val status = s?.authorizationStatus
            val ok = status == UNAuthorizationStatusAuthorized ||
                status == UNAuthorizationStatusProvisional ||
                status == UNAuthorizationStatusEphemeral
            val no = status == UNAuthorizationStatusDenied
            dispatch_async(dispatch_get_main_queue()) {
                granted = ok
                denied = no
            }
        }
    }

    actual fun requestNotifications() {
        if (denied) {
            // The system never re-asks after a denial; Settings is the only way back.
            NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
                UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any?>(), null)
            }
            return
        }
        UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
        ) { ok, _ ->
            dispatch_async(dispatch_get_main_queue()) {
                granted = ok
                denied = !ok
            }
        }
    }

    // RPSystemBroadcastPickerView has no public "show" call; tapping its inner button is the
    // common way to open the system sheet from our own button.
    // It only presents the sheet when it sits in a window, so it lives there invisibly.
    private val picker = RPSystemBroadcastPickerView(CGRectMake(0.0, 0.0, 1.0, 1.0)).apply {
        preferredExtension = BROADCAST_EXTENSION_ID
        showsMicrophoneButton = true
        alpha = 0.0
    }

    actual fun launch(): Boolean {
        if (picker.superview == null) {
            UIApplication.sharedApplication.keyWindow?.addSubview(picker)
        }
        picker.layoutIfNeeded()
        val button = picker.subviews.filterIsInstance<UIButton>().firstOrNull()
        if (button == null) {
            SnapbugLogger.log("CaptureLauncher: broadcast picker has no button (window=${picker.superview != null})")
            return false
        }
        button.sendActionsForControlEvents(UIControlEventAllTouchEvents)
        return true
    }

    internal fun dispose() {
        picker.removeFromSuperview()
    }
}

@Composable
actual fun rememberLatestScreenshotPicker(
    onPicked: (ImageBitmap, ByteArray) -> Unit,
    onEmpty: () -> Unit,
    onDenied: () -> Unit,
): (() -> Unit)? {
    val picked by rememberUpdatedState(onPicked)
    val empty by rememberUpdatedState(onEmpty)
    val deniedCb by rememberUpdatedState(onDenied)
    return remember {
        {
            PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { status ->
                when (status) {
                    PHAuthorizationStatusAuthorized, PHAuthorizationStatusLimited ->
                        fetchLatestScreenshot(
                            onBytes = { bytes -> decodeAndDeliver(bytes, { b, d -> picked(b, d) }, { empty() }) },
                            onEmpty = { dispatch_async(dispatch_get_main_queue()) { empty() } },
                        )
                    PHAuthorizationStatusDenied, PHAuthorizationStatusRestricted ->
                        dispatch_async(dispatch_get_main_queue()) { deniedCb() }
                    else -> dispatch_async(dispatch_get_main_queue()) { empty() }
                }
            }
        }
    }
}

private fun fetchLatestScreenshot(onBytes: (ByteArray) -> Unit, onEmpty: () -> Unit) {
    val options = PHFetchOptions().apply {
        predicate = NSPredicate.predicateWithFormat(
            "(mediaSubtype & %d) != 0",
            PHAssetMediaSubtypePhotoScreenshot,
        )
        sortDescriptors = listOf(NSSortDescriptor("creationDate", ascending = false))
        fetchLimit = 1u
    }
    val asset = PHAsset.fetchAssetsWithMediaType(PHAssetMediaTypeImage, options).firstObject as? PHAsset
    if (asset == null) {
        onEmpty()
        return
    }
    val req = PHImageRequestOptions().apply {
        networkAccessAllowed = true
        version = PHImageRequestOptionsVersionCurrent
    }
    PHImageManager.defaultManager().requestImageDataAndOrientationForAsset(asset, req) { data, _, _, _ ->
        val bytes = data?.toByteArray()
        if (bytes == null || bytes.isEmpty()) onEmpty() else onBytes(bytes)
    }
}

// Decode off the main thread; callbacks always land on main.
private fun decodeAndDeliver(
    bytes: ByteArray,
    onPicked: (ImageBitmap, ByteArray) -> Unit,
    onEmpty: () -> Unit,
) {
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
        val bitmap = try {
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        } catch (_: Throwable) {
            null
        }
        dispatch_async(dispatch_get_main_queue()) {
            if (bitmap == null) onEmpty() else onPicked(bitmap, bytes)
        }
    }
}

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) {
        bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    }
    return bytes
}
