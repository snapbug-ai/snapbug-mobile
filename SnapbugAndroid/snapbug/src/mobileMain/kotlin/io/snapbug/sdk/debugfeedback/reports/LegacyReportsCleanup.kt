package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.SnapbugLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Where reports of the old path (before `.snapbug` packages) live and how they can be removed.
 */
internal sealed interface LegacyReportsLocation {
    val dir: Path

    /**
     * The directory belongs entirely to Snapbug (Android `filesDir/snapbug_issues`) and is deleted
     * recursively.
     */
    data class WholeDir(override val dir: Path) : LegacyReportsLocation

    /**
     * A generically named directory in someone else's place (iOS `Documents/bug_reports`:
     * `Documents` belongs to the host, is visible in Files and backed up). Only what's listed in the
     * old store's `index.json` is deleted, then the index, then the directory if empty. If the index
     * doesn't parse with the old schema, nothing is touched.
     */
    data class IndexedStore(override val dir: Path) : LegacyReportsLocation
}

/**
 * This platform's old reports directory. `null` if the path can't be computed now (Android:
 * `initFileSystem` not called). The platform only names the path and strategy; [LegacyReportsCleanup]
 * does the deleting.
 */
internal expect fun legacyReportsLocation(): LegacyReportsLocation?

/**
 * Whether the entry is a symbolic link (the link itself, not its target). kotlinx-io `FileMetadata`
 * doesn't distinguish links, and following one during recursive delete could wipe someone else's
 * directory it points to.
 */
internal expect fun isSymlink(path: Path): Boolean

/**
 * One-time cleanup of the abandoned old reports directory (`index.json`, screenshots, video).
 * Nothing reads or cleans that directory anymore; without this it would take up the host app's
 * space forever. Temporary: remove once old installs are gone.
 *
 * Runs from [ReportsRuntime.start], i.e. on `init`/`start` and on `updateConfig` with the SDK
 * enabled — once per process, in the background. Errors are logged and never escape; it logs only
 * if something was deleted.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object LegacyReportsCleanup {

    private const val TAG = "LegacyReportsCleanup"
    private const val INDEX_FILE = "index.json"

    private val done = AtomicInt(0)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * An entry of the old store's index (`BugReport` schema): `id`, `type`, `createdAt` are
     * required; file names are those the store wrote next to the index.
     */
    @Serializable
    private class LegacyIndexEntry(
        val id: String,
        val type: String,
        val createdAt: Long,
        val imageFileName: String? = null,
        val thumbnailFileName: String? = null,
        val videoFileName: String? = null,
        val audioFileName: String? = null,
    )

    private val LEGACY_TYPES = setOf("SCREENSHOT", "VIDEO")

    fun runOnce(
        scope: CoroutineScope,
        location: () -> LegacyReportsLocation? = ::legacyReportsLocation,
        fs: FileSystem = SystemFileSystem,
        isLink: (Path) -> Boolean = ::isSymlink,
    ) {
        if (done.load() != 0) return
        // Can't compute the path (Android without initFileSystem): the attempt isn't used up.
        val target = runCatching { location() }.getOrNull() ?: return
        if (!done.compareAndSet(0, 1)) return
        scope.launch {
            runCatching {
                val deleted = when (target) {
                    is LegacyReportsLocation.WholeDir -> deleteTree(fs, target.dir, isLink)
                    is LegacyReportsLocation.IndexedStore -> deleteIndexedStore(fs, target.dir, isLink)
                }
                if (deleted > 0) SnapbugLogger.log("$TAG: removed legacy reports at ${target.dir} ($deleted entries)")
            }.onFailure { SnapbugLogger.logError("$TAG: legacy reports cleanup failed", it) }
        }
    }

    /** Tests only: allow [runOnce] again in this process. */
    internal fun resetForTest() {
        done.store(0)
    }

    /**
     * Recursively deletes [path]; returns the number of deleted entries (files and directories).
     * Doesn't follow symbolic links: a link is deleted as a file, its target is left alone.
     */
    internal fun deleteTree(fs: FileSystem, path: Path, isLink: (Path) -> Boolean = ::isSymlink): Int {
        val link = isLink(path)
        val meta = fs.metadataOrNull(path)
        if (meta == null && !link) return 0
        var count = 0
        if (!link && meta?.isDirectory == true) fs.list(path).forEach { count += deleteTree(fs, it, isLink) }
        fs.delete(path, mustExist = false)
        return count + 1
    }

    /**
     * Deletes from [dir] only the files listed in the old store's `index.json`, then the index, then
     * the directory if it's empty. No index, a link, or not an array of old-schema entries — nothing
     * is deleted. Index names are accepted only as plain file names inside [dir] (no `/`, `\`, `.`,
     * `..`); directories are never deleted by them. Returns the number of deleted entries.
     */
    internal fun deleteIndexedStore(fs: FileSystem, dir: Path, isLink: (Path) -> Boolean = ::isSymlink): Int {
        if (isLink(dir)) return 0
        if (fs.metadataOrNull(dir)?.isDirectory != true) return 0
        val index = Path(dir, INDEX_FILE)
        if (isLink(index)) return 0
        if (fs.metadataOrNull(index)?.isRegularFile != true) return 0
        val entries = runCatching {
            val raw = fs.source(index).buffered().use { it.readByteArray() }.decodeToString()
            json.decodeFromString(ListSerializer(LegacyIndexEntry.serializer()), raw)
        }.getOrNull() ?: return 0
        if (entries.any { it.type !in LEGACY_TYPES }) return 0

        var count = 0
        entries
            .flatMap { listOfNotNull(it.imageFileName, it.thumbnailFileName, it.videoFileName, it.audioFileName) }
            .filter(::isPlainFileName)
            .distinct()
            .forEach { name ->
                val file = Path(dir, name)
                val link = isLink(file)
                val meta = fs.metadataOrNull(file)
                // A link is deleted as a file; a directory with that name isn't ours, leave it.
                if (link || meta?.isRegularFile == true) {
                    fs.delete(file, mustExist = false)
                    count++
                }
            }
        fs.delete(index, mustExist = false)
        count++
        if (fs.list(dir).isEmpty()) {
            fs.delete(dir, mustExist = false)
            count++
        }
        return count
    }

    private fun isPlainFileName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name
}
