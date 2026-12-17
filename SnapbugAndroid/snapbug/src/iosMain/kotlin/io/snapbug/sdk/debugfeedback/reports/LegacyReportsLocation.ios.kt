@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.files.Path
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeSymbolicLink
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * Old path: the iOS report store lived in `Documents/bug_reports`. `Documents`
 * belongs to the host app and the directory name is generic, so only what is
 * listed in the old store's index ([LegacyReportsLocation.IndexedStore]) gets deleted.
 */
internal actual fun legacyReportsLocation(): LegacyReportsLocation? {
    val docs = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: return null
    return LegacyReportsLocation.IndexedStore(Path("$docs/bug_reports"))
}

/** `attributesOfItemAtPath` doesn't follow links: the type is that of the entry itself. */
internal actual fun isSymlink(path: Path): Boolean {
    val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path.toString(), error = null)
        ?: return false
    return attributes[NSFileType] == NSFileTypeSymbolicLink
}
