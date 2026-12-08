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
 * Старый путь: iOS-хранилище отчётов лежало в `Documents/bug_reports`. `Documents`
 * принадлежит приложению-хозяину, а имя каталога общее, поэтому удаляется только то, что
 * перечислено в индексе старого хранилища ([LegacyReportsLocation.IndexedStore]).
 */
internal actual fun legacyReportsLocation(): LegacyReportsLocation? {
    val docs = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: return null
    return LegacyReportsLocation.IndexedStore(Path("$docs/bug_reports"))
}

/** `attributesOfItemAtPath` по ссылке не переходит: тип — у самой записи. */
internal actual fun isSymlink(path: Path): Boolean {
    val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path.toString(), error = null)
        ?: return false
    return attributes[NSFileType] == NSFileTypeSymbolicLink
}
