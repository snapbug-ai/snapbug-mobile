package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.platform.appContextOrNull
import kotlinx.io.files.Path
import java.io.File

/**
 * Старый путь: `BaseBubbleService` и RecorderApp складывали отчёты в `filesDir/snapbug_issues`.
 * Имя принадлежит Snapbug, поэтому каталог удаляется целиком.
 */
internal actual fun legacyReportsLocation(): LegacyReportsLocation? =
    appContextOrNull()?.let {
        LegacyReportsLocation.WholeDir(Path(File(it.filesDir, "snapbug_issues").absolutePath))
    }

/**
 * `java.nio.file.Files.isSymbolicLink` есть только с API 26, а minSdk модуля 23. Поэтому
 * классическая проверка через канонический путь: родитель приводится к каноническому виду,
 * и если канонический путь самой записи отличается от абсолютного, запись — ссылка.
 */
internal actual fun isSymlink(path: Path): Boolean {
    val file = File(path.toString())
    val parent = file.absoluteFile.parentFile?.canonicalFile ?: return false
    val candidate = File(parent, file.name)
    return candidate.canonicalFile != candidate.absoluteFile
}
