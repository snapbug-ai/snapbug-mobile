package io.snapbug.sdk.lite

import io.snapbug.reportcore.PackageTransport
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.io.files.FileSystem
import kotlinx.io.files.SystemFileSystem

/**
 * Durable delivery runtime for `snapbug-lite`: holds freshly written `.snapbug` packages in
 * [store] until a connection is available, caps the on-device backlog at [capBytes] (default
 * 20 MB — far below `ReportStore`'s own 500 MB `maxBytes`, which only bounds already-`SENT`
 * packages kept around for history) and drives [queue] off a connectivity signal.
 *
 * `ReportStore` itself never evicts a `pending`/`sending` report — only [ReportStore.markSent]
 * triggers its limit, and that limit only removes `SENT` ones (`ReportStore.enforceLimit`).
 * Lite needs a second, much tighter limit on reports that have NOT gone out yet (a release
 * build may sit offline for a long time), so [submit] evicts oldest-first itself, calling the
 * existing [ReportStore.deleteUnlessSending] (no new `report` API was needed for this).
 *
 * Lite also has no report list UI (unlike the full `debug-feedback` module): nobody ever sees
 * a `SENT` or `rejected` entry sitting in the store, so there is no reason to keep either —
 * see [sweep].
 */
internal class LiteRuntime(
    private val store: ReportStore,
    private val queue: ReportQueue,
    private val scope: CoroutineScope,
    private val capBytes: Long = DEFAULT_CAP_BYTES,
    private val log: (String) -> Unit = {},
    private val fs: FileSystem = SystemFileSystem,
) {

    /**
     * Adds [pkg] to [store], evicting the oldest still-`pending` reports first so that the
     * backlog ([ReportStatus.PENDING] + [ReportStatus.SENDING] bytes, `SENT` is
     * `ReportStore`'s own business) plus the new package stays within [capBytes]. A report
     * currently `sending` is never evicted — [ReportStore.deleteUnlessSending] refuses it —
     * so eviction moves on to the next-oldest pending candidate instead of retrying the same
     * one forever.
     *
     * If the new package alone is already >= [capBytes] (or everything evictable has been
     * evicted and the cap is still exceeded), it is still added — losing the report the user
     * just filed is worse than a temporary overshoot — but a warning is logged.
     *
     * A [pkg] whose `reportId` is already in [store] (any status — `pending`, `sending`, even a
     * stale `sent`/rejected one not yet swept) is a no-op: this is NOT the normal path (every
     * real report gets a fresh UUID — see `LiteController.report`), only a defence against a
     * duplicate call reaching here regardless. Without this guard, re-running the eviction loop
     * below would double-count the "new" package's size against the cap (it is already counted
     * once, from the first submit) and could evict an unrelated, still-needed pending report.
     *
     * A last-resort safety net against [MAX_PACKAGE_BYTES] (the License Server inbox's own
     * limit): [LiteReportActivity] already tries to re-encode an oversize screenshot smaller
     * before ever calling this, but if [pkg] is still over the limit — or reaches here by any
     * other path — it is dropped (never added to [store], never queued) instead of being sent
     * to the server only to come back a 413 and get rejected/deleted anyway. The package file
     * itself (already written to [store]'s directory by `LiteReportWriter`, *before* `submit`
     * is called) is deleted here too, so nothing orphaned is left on disk.
     */
    suspend fun submit(pkg: WrittenPackage) {
        val reportId = pkg.manifest.reportId
        if (store.state(reportId) != null) {
            log("LiteRuntime: report $reportId is already in the store; ignoring duplicate submit")
            return
        }
        if (pkg.digest.size > MAX_PACKAGE_BYTES) {
            log(
                "LiteRuntime: report $reportId package is ${pkg.digest.size}B, exceeds the server's " +
                    "${MAX_PACKAGE_BYTES}B limit; dropping without queueing",
            )
            runCatching { fs.delete(pkg.path, mustExist = false) }
            return
        }
        val newSize = pkg.digest.size
        while (true) {
            val active = store.list().reports.filter { it.state.status != ReportStatus.SENT }
            val total = active.sumOf { it.state.size }
            if (total + newSize <= capBytes) break
            val oldestPending = active
                .filter { it.state.status == ReportStatus.PENDING && !it.state.corrupt }
                .minByOrNull { it.state.createdAtMs }
            if (oldestPending == null) {
                log(
                    "LiteRuntime: cap ${capBytes}B exceeded (backlog ${total}B + new ${newSize}B) " +
                        "with nothing left to evict; adding ${pkg.manifest.reportId} anyway",
                )
                break
            }
            // Loses the mutex race to a concurrent claim (report just became SENDING): the
            // next loop iteration simply picks the next-oldest PENDING candidate instead.
            store.deleteUnlessSending(oldestPending.reportId)
        }
        store.add(pkg)
        queue.onReportAdded(scope)
    }

    /**
     * Runs [queue] off [connected] and keeps [store] swept of reports lite no longer has any
     * use for (see [sweep]). [ReportQueue.stateChanges] is a `StateFlow`, so starting to
     * collect it immediately re-delivers its current value to this new collector before any
     * real tick — that alone runs the first sweep (cleaning up a `SENT`/`rejected` leftover
     * from a previous process) without a separate initial `launch { sweep() }`. Every later
     * tick — right after the queue itself has recorded an outcome in the store — runs it again.
     *
     * Sweeping cannot happen *inside* a [PackageTransport.deliver] call (e.g. by decorating
     * the transport): when `deliver()` returns, the report is still
     * `SENDING` in [store] — [ReportQueue.flush] only calls `markSent`/`markRejected` AFTER
     * `deliver()` has already returned control to it, and [ReportStore.deleteUnlessSending]
     * refuses to delete a `SENDING` report. [ReportQueue.stateChanges] already exists
     * specifically to signal "the store changed", and ticks again right after that
     * `markSent`/`markRejected` call — by the time a [sweep] triggered by it runs, the
     * report's new, final status is visible. No `report` change was needed.
     *
     * Everything is launched as a child of one outer [Job] (returned here) so cancelling it
     * stops both the queue's own collector and this sweeping — structured concurrency, no
     * separate job to track. The sweep collector guards each tick with [safeSweep]: an
     * unguarded [ReportStore] exception (disk I/O, corrupt state file, …) inside the `collect`
     * block would otherwise cancel this whole coroutine — and, being the parent, its sibling
     * `queue.launchIn` child too — silently killing delivery for the rest of the process.
     */
    fun start(connected: Flow<Boolean>): Job = scope.launch {
        launch { queue.stateChanges.collect { safeSweep() } }
        queue.launchIn(this, connected)
    }

    /**
     * Same catch-and-log shape as [ReportQueue]'s own `runFlushCatching`: a real cancellation
     * propagates (so the coroutine still stops when its [Job] is cancelled), anything else is
     * logged via [log] and swallowed — one failed sweep (e.g. a transient disk error) must not
     * take down the collector it runs in, which would otherwise also kill the sibling
     * `queue.launchIn` job (both are children of the same [start] coroutine) and silently stop
     * all delivery for the rest of the process.
     */
    private suspend fun safeSweep() {
        try {
            sweep()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("LiteRuntime.sweep failed: ${e.message ?: e::class.simpleName ?: "error"}")
        }
    }

    /**
     * Removes every report lite has no further use for: `SENT` (delivered — lite has no
     * report list to show it in, unlike `ReportStore`'s 500 MB history limit for
     * debug-feedback's UI) and `pending && rejected` (the desktop/inbox refused it outright;
     * lite has no "Send again" button, so keeping it around forever like `debug-feedback`
     * does would just leak space). A `pending && !rejected` report (temporary failure) is
     * left alone — [ReportQueue] retries it on the next connection by design.
     *
     * [ReportStore.deleteUnlessSending] refuses a `SENDING` report; that is never one of the
     * two cases matched below, so it is never attempted here. Callers go through [safeSweep],
     * not this directly, so a `ReportStore` exception here cannot kill the collector it runs in.
     */
    private suspend fun sweep() {
        for (report in store.list().reports) {
            val state = report.state
            when {
                state.status == ReportStatus.SENT -> store.deleteUnlessSending(report.reportId)
                state.status == ReportStatus.PENDING && state.rejected -> {
                    // reportId + reason only — never the ingest key, which never reaches this class.
                    log("LiteRuntime: report ${report.reportId} rejected (${state.lastError}); removing")
                    store.deleteUnlessSending(report.reportId)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_CAP_BYTES: Long = 20L * 1024 * 1024

        /** Matches the License Server inbox's `InboxRoutes.MAX_BODY_BYTES` — a package over
         *  this is a guaranteed 413, never worth queueing. */
        const val MAX_PACKAGE_BYTES: Long = 10L * 1024 * 1024
    }
}
