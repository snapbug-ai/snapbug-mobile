package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/** Starts capturing other apps: the Android bubble, or the iOS system broadcast sheet. */
@Composable
expect fun rememberCaptureLauncher(): CaptureLauncher

expect class CaptureLauncher {
    /** Android: overlay permission granted. iOS: always true (the system sheet asks). */
    val canDrawOverlays: Boolean

    /** Android: the bubble service is running (observable). iOS: always false. */
    val isRunning: Boolean

    /** Android: stops the bubble. iOS: no-op. */
    fun stop()

    /** Android: opens overlay settings. iOS: no-op. */
    fun requestOverlayPermission()

    /** Android: usage access granted, so a report names the captured app. iOS: always true (nothing to ask). */
    val canNameCapturedApp: Boolean

    /** Android: opens usage access settings. iOS: no-op. */
    fun requestCapturedAppAccess()
    val notificationsGranted: Boolean
    fun requestNotifications()
    /** False when the start could not even be triggered (iOS: no picker button). */
    fun launch(): Boolean
}

/** iOS: newest screenshot in Photos; onEmpty = none found, onDenied = Photos access refused. Android: null. */
@Composable
expect fun rememberLatestScreenshotPicker(
    onPicked: (ImageBitmap, ByteArray) -> Unit,
    onEmpty: () -> Unit,
    onDenied: () -> Unit,
): (() -> Unit)?
