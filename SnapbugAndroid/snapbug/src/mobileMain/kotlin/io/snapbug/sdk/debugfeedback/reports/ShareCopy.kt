package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlin.random.Random

/**
 * Copies [source] to [shareDir]/[fileName] for the system "Share". The directory is created and
 * previous copies in it are deleted: it holds only the last handed-out copy, so space taken by
 * packages up to 1 GiB doesn't pile up. The copy is streamed with a [SHARE_COPY_BUFFER] buffer;
 * the file is never read into memory whole. A partial copy (no space, source gone) is deleted and
 * the error goes to the caller. [expectedSize] is the package size from `state.json`: a mismatch
 * means the wrong thing was copied, and the copy is deleted too.
 *
 * Written to a temp `*.part` and renamed to [fileName] only when complete, so the name handed out
 * never points to a partial file, even if a concurrent share cleans the directory (it leaves
 * `*.part` alone).
 *
 * Blocking: call off the UI thread only.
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
 * Writes [bytes] to [shareDir]/[fileName] for "Share" (screenshot). Previous copies are deleted as
 * in [copyForShare]; written via `*.part`, a partial file is deleted. Blocking.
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
 * Creates [shareDir], deletes previous copies from it and returns the "temp file — final path"
 * pair. Other `*.part` files are left alone: a concurrent share is writing them right now; abandoned
 * ones (process killed mid-copy) sit in cache/`tmp`, which the system cleans itself. The temp name
 * is unique so two shares of one report don't write the same file.
 */
internal fun freshShareTarget(fs: FileSystem, shareDir: Path, fileName: String): Pair<Path, Path> {
    fs.createDirectories(shareDir)
    // There are no subdirectories here; something undeletable (held by another process) doesn't block the new copy.
    for (old in fs.list(shareDir)) {
        if (!old.name.endsWith(PART_SUFFIX)) runCatching { fs.delete(old, mustExist = false) }
    }
    val part = Path(shareDir, "$fileName.${Random.nextLong().toULong().toString(16)}$PART_SUFFIX")
    return part to Path(shareDir, fileName)
}

private const val PART_SUFFIX = ".part"

/** Cache subdirectory (Android) or `NSTemporaryDirectory()` subdirectory (iOS) for "Share" copies. */
internal const val SHARE_DIR_NAME = "snapbug_share"

internal const val SHARE_COPY_BUFFER = 64 * 1024
