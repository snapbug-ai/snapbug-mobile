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
 * Durable delivery runtime for `snapbug-lite`: holds `.snapbug` packages in [store] until a
 * connection is available, caps the unsent backlog at [capBytes] and drives [queue] off a
 * connectivity signal.
 *
 * `ReportStore`'s own limit only evicts `SENT` reports. A release build may sit offline for a
 * long time, so [submit] enforces a much tighter cap on unsent reports, evicting oldest-first.
 * Lite has no report list UI, so `SENT` and rejected entries are dropped right away ([sweep]).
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
     * Adds [pkg] to [store], evicting the oldest `pending` reports so the unsent backlog plus
     * the new package stays within [capBytes]. A `sending` report is never evicted. If nothing
     * evictable is left, the package is still added (losing the report the user just filed is
     * worse than a temporary overshoot) and a warning is logged.
     *
     * A duplicate `reportId` is ignored; re-running eviction for it would double-count its size
     * and could evict an unrelated pending report.
     *
     * A package over [MAX_PACKAGE_BYTES] (the server's limit) is dropped and its file deleted
     * instead of being queued only to be rejected with 413.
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
            // May lose the race to a concurrent claim (report just became SENDING); the next
            // iteration then picks the next-oldest PENDING one.
            store.deleteUnlessSending(oldestPending.reportId)
        }
        store.add(pkg)
        queue.onReportAdded(scope)
    }

    /**
     * Runs [queue] off [connected] and sweeps [store] on every [ReportQueue.stateChanges] tick.
     * Being a `StateFlow`, it delivers its current value at once, so leftovers from a previous
     * process are swept on start.
     *
     * Sweeping cannot live inside [PackageTransport.deliver]: the report is still `SENDING`
     * until the queue records the outcome after `deliver()` returns, and that is exactly when
     * `stateChanges` ticks.
     *
     * Cancelling the returned [Job] stops both the queue and the sweeping.
     */
    fun start(connected: Flow<Boolean>): Job = scope.launch {
        launch { queue.stateChanges.collect { safeSweep() } }
        queue.launchIn(this, connected)
    }

    /**
     * One failed sweep must not kill the collector: it shares a parent with the
     * `queue.launchIn` job, so an escaping exception would silently stop all delivery.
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
     * Removes `SENT` reports (lite has no report list) and rejected ones (lite has no
     * "Send again"). Pending reports after a temporary failure stay for the queue to retry.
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

        /** The server inbox's body limit; a larger package is a guaranteed 413. */
        const val MAX_PACKAGE_BYTES: Long = 10L * 1024 * 1024
    }
}
