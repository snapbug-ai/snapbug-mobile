package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable

/**
 * Platform-specific overlay launcher.
 * On Android: starts the FAB overlay service.
 * On iOS: no-op (iOS doesn't support system overlays).
 */
@Composable
expect fun rememberOverlayLauncher(): OverlayLauncherState

expect class OverlayLauncherState {
    val isAvailable: Boolean
    val hasPermission: Boolean
    fun launch()
}
