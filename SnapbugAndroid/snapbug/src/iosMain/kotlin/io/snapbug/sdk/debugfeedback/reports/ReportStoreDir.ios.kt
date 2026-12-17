package io.snapbug.sdk.debugfeedback.reports

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.files.Path
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

@OptIn(ExperimentalForeignApi::class)
internal actual fun reportStoreDir(): Path {
    val fm = NSFileManager.defaultManager
    val base = checkNotNull(fm.URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask).firstOrNull() as? NSURL) {
        "no Application Support directory"
    }
    val dir = checkNotNull(base.URLByAppendingPathComponent("snapbug/reports", isDirectory = true))
    fm.createDirectoryAtURL(dir, withIntermediateDirectories = true, attributes = null, error = null)
    // Excluded from iCloud backup: reports are debug data, no reason for them to be in the cloud.
    dir.setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
    return Path(checkNotNull(dir.path))
}
