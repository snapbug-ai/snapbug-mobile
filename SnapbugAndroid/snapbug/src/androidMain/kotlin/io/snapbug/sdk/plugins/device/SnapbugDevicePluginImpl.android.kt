package io.snapbug.sdk.plugins.device

import io.snapbug.sdk.SnapbugContext

internal actual fun restartApp(context: SnapbugContext) {
}

@Suppress("DEPRECATION")
internal actual fun getDeviceSerial(): String {
    return android.os.Build.SERIAL.takeIf { it != "unknown" && it.isNotBlank() }
        ?: android.os.Build.DEVICE
}