package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import java.io.File

internal actual fun buildDebugFeedbackFileFromPath(path: String): SnapbugFile? {
    val file = File(path)
    if (!file.exists() || !file.isFile) return null
    return SnapbugFile(file)
}

internal actual fun installDeviceInfo(): InstallDevice? = InstallDevice(
    model = android.os.Build.MODEL.orEmpty(),
    manufacturer = android.os.Build.MANUFACTURER.orEmpty(),
    fingerprint = android.os.Build.FINGERPRINT.orEmpty(),
)
