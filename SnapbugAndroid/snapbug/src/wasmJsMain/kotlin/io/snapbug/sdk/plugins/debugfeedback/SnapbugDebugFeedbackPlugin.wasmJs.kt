package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.dsl.SnapbugMarker

// The browser has no file-system paths — report attachments are handled
// by the caller as in-memory blobs, so a path lookup never resolves.
@OptIn(SnapbugMarker::class)
internal actual fun buildDebugFeedbackFileFromPath(path: String): SnapbugFile? = null

internal actual fun installDeviceInfo(): InstallDevice? = null
