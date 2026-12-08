package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile

internal actual fun buildDebugFeedbackFileFromPath(path: String): SnapbugFile? {
    val file = SnapbugFile(path)
    return if (file.exists()) file else null
}

internal actual fun installDeviceInfo(): InstallDevice? = null
