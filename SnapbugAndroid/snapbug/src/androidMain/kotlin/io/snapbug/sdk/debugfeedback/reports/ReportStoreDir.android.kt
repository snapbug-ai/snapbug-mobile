package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.platform.appContextOrNull
import kotlinx.io.files.Path
import java.io.File

internal actual fun reportStoreDir(): Path {
    val context = checkNotNull(appContextOrNull()) { "initFileSystem(context) was not called" }
    // noBackupFilesDir, а не filesDir: отчёты — отладочные данные, в auto-backup им незачем.
    return Path(File(context.noBackupFilesDir, "snapbug/reports").apply { mkdirs() }.absolutePath)
}
