package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlin.random.Random

/**
 * Копия [source] в [shareDir]/[fileName] для системного «Поделиться». Каталог создаётся;
 * прежние копии в нём удаляются — каталог держит только последнюю отданную наружу копию, и
 * место, занятое пакетами до 1 ГиБ, не копится. Копирование потоковое, буфером
 * [SHARE_COPY_BUFFER]: файл целиком в память не читается. Недописанная копия (нет места,
 * исходник исчез) удаляется, ошибка уходит вызывающему. [expectedSize] — размер пакета по
 * `state.json`: расхождение значит, что скопировано не то, и копия тоже удаляется.
 *
 * Пишется во временный `*.part` и только целиком переименовывается в [fileName]: под именем,
 * которое уходит наружу, недописанного файла не бывает, даже если параллельный share чистит
 * каталог (он `*.part` не трогает).
 *
 * Блокирующий вызов: только вне UI-потока.
 */
internal fun copyForShare(
    fs: FileSystem,
    source: Path,
    shareDir: Path,
    fileName: String,
    expectedSize: Long? = null,
): Path {
    val (part, target) = freshShareTarget(fs, shareDir, fileName)
    try {
        var copied = 0L
        fs.source(source).buffered().use { src ->
            fs.sink(part).buffered().use { out ->
                val buffer = ByteArray(SHARE_COPY_BUFFER)
                while (true) {
                    val n = src.readAtMostTo(buffer, 0, buffer.size)
                    if (n == -1) break
                    out.write(buffer, 0, n)
                    copied += n
                }
            }
        }
        if (expectedSize != null && copied != expectedSize) {
            throw IOException("copied $copied bytes of $source, expected $expectedSize")
        }
        fs.atomicMove(part, target)
        return target
    } catch (e: Throwable) {
        runCatching { fs.delete(part, mustExist = false) }
        throw e
    }
}

/**
 * [bytes] в [shareDir]/[fileName] для «Поделиться» (скриншот). Прежние копии в каталоге
 * удаляются, как в [copyForShare]; запись идёт через `*.part`, недописанный файл удаляется.
 * Блокирующий вызов.
 */
internal fun writeForShare(fs: FileSystem, bytes: ByteArray, shareDir: Path, fileName: String): Path {
    val (part, target) = freshShareTarget(fs, shareDir, fileName)
    try {
        fs.sink(part).buffered().use { it.write(bytes) }
        fs.atomicMove(part, target)
        return target
    } catch (e: Throwable) {
        runCatching { fs.delete(part, mustExist = false) }
        throw e
    }
}

/**
 * Создаёт [shareDir], удаляет из него прежние копии и возвращает пару «временный файл — итоговый
 * путь». Чужие `*.part` не трогаются: их прямо сейчас пишет параллельный share; брошенные
 * (процесс убит посреди копии) лежат в кэше/`tmp`, который система чистит сама. Имя временного
 * файла уникально, чтобы два share одного отчёта не писали в один файл.
 */
internal fun freshShareTarget(fs: FileSystem, shareDir: Path, fileName: String): Pair<Path, Path> {
    fs.createDirectories(shareDir)
    // Подкаталогов здесь не бывает; неудаляемое (занятое другим процессом) не мешает новой копии.
    for (old in fs.list(shareDir)) {
        if (!old.name.endsWith(PART_SUFFIX)) runCatching { fs.delete(old, mustExist = false) }
    }
    val part = Path(shareDir, "$fileName.${Random.nextLong().toULong().toString(16)}$PART_SUFFIX")
    return part to Path(shareDir, fileName)
}

private const val PART_SUFFIX = ".part"

/** Подкаталог кэша (Android) или `NSTemporaryDirectory()` (iOS), куда кладутся копии для «Поделиться». */
internal const val SHARE_DIR_NAME = "snapbug_share"

internal const val SHARE_COPY_BUFFER = 64 * 1024
