package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberOverlayLauncher(): OverlayLauncherState {
    return remember { OverlayLauncherState() }
}

actual class OverlayLauncherState {
    actual val isAvailable: Boolean = false
    actual val hasPermission: Boolean = false
    actual fun launch() { /* iOS does not support system overlays */ }
}
