package io.snapbug.reportcore

import io.snapbug.reportpackage.InvalidPackageException
import io.snapbug.reportpackage.PackageDigest
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Clock

@InternalSnapbugApi
class StoredReport(
    val reportId: String,
    val state: ReportState,
    /** `null` if the package can't be read: show it as corrupt and let the user delete it. */
    val manifest: ReportManifest?,
    val thumbnail: ByteArray?,
) {
    val isCorrupt: Boolean get() = manifest == null
}

@InternalSnapbugApi
class ReportListing(
    val reports: List<StoredReport>,
    /** Unsent reports alone exceed the size limit ("low space, unsent reports"). */
    val lowSpaceWithPending: Boolean,
)

/**
 * Finished `<reportId>.snapbug` packages and their delivery state (`state.json`). There is no
 * separate index with copied data: the list is built from package heads. All operations are
 * serialized by a mutex and run on the IO dispatcher.
 */
@InternalSnapbugApi
class ReportStore(
    val dir: Path,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val fs: FileSystem = SystemFileSystem,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val reader = ReportPackageReader(fs)
    private val stateFile = ReportStateFile(fs, Path(dir, STATE_FILE))
    private var states: MutableMap<String, ReportState> = mutableMapOf()
    private var opened = false

    fun packagePath(reportId: String): Path {
        require(PackagePaths.isValidReportId(reportId)) { "unsafe reportId $reportId" }
        return Path(dir, reportId + EXTENSION)
    }

    /** Reconciles with disk: deletes `.tmp`, resets `sending` → `pending`, adopts packages without state, drops state without a package. */
    suspend fun open() = locked {
        fs.createDirectories(dir)
        val onDisk = HashSet<String>()
        for (file in fs.list(dir)) {
            val name = file.name
            when {
                name.endsWith(".tmp") -> runCatching { fs.delete(file, mustExist = false) }
                name.endsWith(EXTENSION) -> {
                    val id = name.removeSuffix(EXTENSION)
                    if (PackagePaths.isValidReportId(id)) onDisk += id
                }
            }
        }
        val loaded = stateFile.load()
        val merged = mutableMapOf<String, ReportState>()
        for (id in onDisk) {
            val known = loaded[id]
            merged[id] = when {
                known == null -> adopt(id)
                known.status == ReportStatus.SENDING -> known.copy(status = ReportStatus.PENDING)
                else -> known
            }
        }
        states = merged
        enforceLimit()
        stateFile.save(states)
        opened = true
    }

    /** [projectRoom]: see [ReportState.projectRoom]. */
    suspend fun add(written: WrittenPackage, projectRoom: String? = null) = locked {
        checkOpened()
        val id = written.manifest.reportId
        require(written.path == packagePath(id)) { "package ${written.path} is not at ${packagePath(id)}" }
        // Save-before-mutate: `states` changes only after a successful save, otherwise a failed
        // write would leave an in-memory entry that isn't on disk.
        val updated = states.toMutableMap()
        updated[id] = ReportState(
            ReportStatus.PENDING,
            written.digest.size,
            written.digest.sha256,
            written.manifest.createdAtMs,
            projectRoom = projectRoom?.takeIf { written.manifest.projectId != null },
        )
        stateFile.save(updated)
        states = updated
    }

    suspend fun list(): ReportListing = locked {
        checkOpened()
        val reports = states.entries
            .map { (id, state) -> read(id, state) }
            .sortedByDescending { it.state.createdAtMs }
        ReportListing(reports, lowSpaceWithPending = pendingBytes() > maxBytes)
    }

    /**
     * Send candidates, oldest first. Excludes corrupt reports ([ReportState.corrupt]), so a broken
     * file can't block the queue, and reports rejected by the desktop ([ReportState.rejected]),
     * which are retried only via [clearRejected].
     */
    suspend fun pendingOldestFirst(): List<String> = locked {
        checkOpened()
        states.entries.filter { it.value.isSendable() }
            .sortedBy { it.value.createdAtMs }
            .map { it.key }
    }

    suspend fun state(reportId: String): ReportState? = locked {
        checkOpened()
        states[reportId]
    }

    /** Unconditionally marks `sending` (for state tests); the queue uses [claimForSending]. */
    suspend fun markSending(reportId: String) = update(reportId) { it.copy(status = ReportStatus.SENDING) }

    /**
     * Claims a report for sending: `pending` (not `corrupt`, not `rejected`) → `sending` under one
     * mutex hold, returning the new state; otherwise (deleted, already `sending`/`sent`, corrupt,
     * rejected) returns `null`. Separate `state()` and [markSending] calls would leave a window in
     * which [deleteUnlessSending] removes the report and the transport gets size/sha256 of a
     * deleted package. Called only by the queue.
     */
    suspend fun claimForSending(reportId: String): ReportState? = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked null
        if (!current.isSendable()) return@locked null
        val claimed = current.copy(status = ReportStatus.SENDING)
        // Save-before-mutate, as in update().
        val updated = states.toMutableMap()
        updated[reportId] = claimed
        stateFile.save(updated)
        states = updated
        claimed
    }

    /** Marks `sent` and applies the size limit right away: the oldest sent reports may be deleted. */
    suspend fun markSent(reportId: String) = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked
        states[reportId] = current.copy(status = ReportStatus.SENT, sentAtMs = clock(), lastError = null, rejected = false)
        enforceLimit()
        stateFile.save(states)
    }

    /** Transient failure: `pending` with a reason; the next connection retries it automatically. */
    suspend fun markFailed(reportId: String, error: String) = update(reportId) {
        it.copy(status = ReportStatus.PENDING, attempts = it.attempts + 1, lastError = error, rejected = false)
    }

    /**
     * Final rejection by the desktop: `pending` with a reason and [ReportState.rejected] in one
     * write, so a queue pass can't pick the report up between the two.
     */
    suspend fun markRejected(reportId: String, reason: String) = update(reportId) {
        it.copy(status = ReportStatus.PENDING, attempts = it.attempts + 1, lastError = reason, rejected = true)
    }

    /**
     * "Send again": clears [ReportState.rejected], so the next queue pass treats those reports like
     * any other `pending`. [ReportState.lastError] is kept so the "not sent" badge shows the reason
     * until the next attempt. Does not touch disk if nothing changed.
     */
    suspend fun clearRejected(reportId: String? = null) = locked {
        checkOpened()
        fun targets(id: String, state: ReportState) = state.rejected && (reportId == null || id == reportId)
        if (states.none { (id, state) -> targets(id, state) }) return@locked
        // Save-before-mutate, as in update().
        val updated = states.mapValues { (id, state) -> if (targets(id, state)) state.copy(rejected = false) else state }
            .toMutableMap()
        stateFile.save(updated)
        states = updated
    }

    suspend fun delete(reportId: String) = locked {
        checkOpened()
        fs.delete(packagePath(reportId), mustExist = false)
        if (states.remove(reportId) != null) stateFile.save(states)
    }

    /**
     * Like [delete], but refuses (`false`) if the report is `sending`. Check and delete run under one
     * mutex hold, so the queue can't claim the report in between ([claimForSending] waits on the
     * same mutex) and the transport never loses its file mid-transfer.
     */
    suspend fun deleteUnlessSending(reportId: String): Boolean = locked {
        checkOpened()
        if (states[reportId]?.status == ReportStatus.SENDING) return@locked false
        fs.delete(packagePath(reportId), mustExist = false)
        if (states.remove(reportId) != null) stateFile.save(states)
        true
    }

    private suspend fun update(reportId: String, change: (ReportState) -> ReportState) = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked
        // Save-before-mutate, as in add(): a failed stateFile.save() must not leave `states`
        // with an entry that isn't on disk.
        val updated = states.toMutableMap()
        updated[reportId] = change(current)
        stateFile.save(updated)
        states = updated
    }

    private fun checkOpened() = check(opened) { "ReportStore.open() was not called" }

    private fun ReportState.isSendable(): Boolean = status == ReportStatus.PENDING && !corrupt && !rejected

    /** Deletes the oldest `sent` reports while the total exceeds the limit. Never touches `pending`/`sending`. */
    private fun enforceLimit() {
        var total = states.values.sumOf { it.size }
        if (total <= maxBytes) return
        // Pairs, not Map.Entry: a Kotlin/Native HashMap entry becomes invalid after states.remove,
        // and reading its key in the loop throws ConcurrentModificationException.
        val victims = states.filter { it.value.status == ReportStatus.SENT }
            .map { it.key to it.value }
            .sortedBy { it.second.sentAtMs ?: 0L }
        for ((id, state) in victims) {
            if (total <= maxBytes) break
            fs.delete(packagePath(id), mustExist = false)
            states.remove(id)
            total -= state.size
        }
    }

    private fun adopt(id: String): ReportState {
        val path = packagePath(id)
        // A broken or unreadable file must not crash open(): adopt it as pending with an empty
        // digest and mark it corrupt (the queue never sends it); list() shows it as corrupt.
        val digest = try {
            PackageDigest.of(path, fs)
        } catch (e: IOException) {
            null
        }
        if (digest == null) {
            return ReportState(ReportStatus.PENDING, size = 0L, sha256 = "", createdAtMs = 0L, corrupt = true)
        }
        val createdAt = try {
            reader.readManifest(path).createdAtMs
        } catch (e: InvalidPackageException) {
            null
        } catch (e: IOException) {
            null
        }
        return ReportState(
            ReportStatus.PENDING, digest.size, digest.sha256,
            createdAtMs = createdAt ?: 0L, corrupt = createdAt == null,
        )
    }

    private fun read(id: String, state: ReportState): StoredReport = try {
        val head = reader.readHead(packagePath(id))
        StoredReport(id, state, head.manifest, head.thumbnail)
    } catch (e: InvalidPackageException) {
        StoredReport(id, state, null, null)
    } catch (e: IOException) {
        StoredReport(id, state, null, null)
    }

    private fun pendingBytes(): Long = states.values.filter { it.status != ReportStatus.SENT }.sumOf { it.size }

    private suspend fun <T> locked(block: () -> T): T = withContext(io) { mutex.withLock { block() } }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 500L * 1024 * 1024
        private const val STATE_FILE = "state.json"
        private const val EXTENSION = ".snapbug"
    }
}
