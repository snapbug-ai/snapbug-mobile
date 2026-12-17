package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.platform.appContextOrNull
import kotlinx.io.files.Path
import java.io.File

internal actual fun reportStoreDir(): Path {
    val context = checkNotNull(appContextOrNull()) { "initFileSystem(context) was not called" }
    // noBackupFilesDir, not filesDir: reports are debug data and have no business in auto-backup.
    return Path(File(context.noBackupFilesDir, "snapbug/reports").apply { mkdirs() }.absolutePath)
}
