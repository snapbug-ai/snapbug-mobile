package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.platform.appContextOrNull
import kotlinx.io.files.Path
import java.io.File

/**
 * The old path: `BaseBubbleService` and RecorderApp stored reports in `filesDir/snapbug_issues`.
 * The name belongs to Snapbug, so the directory is deleted entirely.
 */
internal actual fun legacyReportsLocation(): LegacyReportsLocation? =
    appContextOrNull()?.let {
        LegacyReportsLocation.WholeDir(Path(File(it.filesDir, "snapbug_issues").absolutePath))
    }

/**
 * `java.nio.file.Files.isSymbolicLink` exists only since API 26, and the module's minSdk is 23. Hence
 * the classic canonical-path check: the parent is canonicalized,
 * and if the entry's own canonical path differs from its absolute path, the entry is a link.
 */
internal actual fun isSymlink(path: Path): Boolean {
    val file = File(path.toString())
    val parent = file.absoluteFile.parentFile?.canonicalFile ?: return false
    val candidate = File(parent, file.name)
    return candidate.canonicalFile != candidate.absoluteFile
}
