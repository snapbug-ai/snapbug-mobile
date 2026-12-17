package io.snapbug.reportcore

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@InternalSnapbugApi
sealed interface DeliveryOutcome {
    /** The desktop acknowledged receipt (`packageAck`). */
    class Delivered(val taskId: String) : DeliveryOutcome
    /** Transient failure (channel, timeout): the queue pass stops. */
    class Failed(val error: String) : DeliveryOutcome
    /** The desktop rejected the package for good (`packageReject{restart=false}`): the report
     *  stays pending with lastError and the `rejected` flag (no automatic resend, only on user
     *  request), and the pass moves on to the next report. */
    class Rejected(val reason: String) : DeliveryOutcome
}

/** Delivers one package to the desktop (the `packageOffer`…`packageAck` protocol). */
@InternalSnapbugApi
fun interface PackageTransport {
    suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome
}

/**
 * Sends `pending` reports one at a time, oldest first; the list is re-read after each send, so a
 * report added during a pass still goes out on this connection. The first transient failure
 * ([DeliveryOutcome.Failed]) stops the whole pass: the channel is most likely gone, and the retry
 * happens on the next connection or on user request, never in a loop within one connection. A
 * final rejection ([DeliveryOutcome.Rejected]) affects only that report: it stays `pending` with
 * `lastError` and [ReportState.rejected], and the pass continues. [ReportStore.pendingOldestFirst]
 * skips rejected reports on this and later connections; only "Send again"
 * ([ReportStore.clearRejected] before [flush]) puts them back.
 *
 * A pass can't loop forever: every picked report leaves the candidate set (sent, rejected,
 * deleted between pick and claim, or a transient failure that stops the pass).
 *
 * The pass is guarded by an atomic [STATE_IDLE]/[STATE_RUNNING]/[STATE_RERUN] state rather than a
 * mutex: a concurrent [flush] during a running pass neither blocks nor gets lost; it raises the
 * state to [STATE_RERUN]. When `pending` is empty, the running pass tries RUNNING → IDLE via
 * `compareAndSet`; if that fails, someone asked for a rerun, so it returns to RUNNING and checks
 * again. Because `compareAndSet` is atomic, a request racing with "found nothing" is never lost.
 */
@OptIn(ExperimentalAtomicApi::class)
@InternalSnapbugApi
class ReportQueue(
    private val store: ReportStore,
    private val transport: PackageTransport,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
) {
    /** Test hook: called after a report is picked and before it is claimed for sending. */
    internal var onPicked: suspend (reportId: String) -> Unit = {}

    private val state = AtomicInt(STATE_IDLE)

    private val connectedFlag = AtomicInt(0)

    private val _stateChanges = MutableStateFlow(0L)

    /**
     * Ticks whenever the queue itself changes a report state (`sending`, `sent`, failure); only
     * the change matters, not the value. The report list rereads the store on each tick, since
     * queue passes bypass it and "sending"/"sent" would otherwise never reach the screen.
     */
    val stateChanges: StateFlow<Long> = _stateChanges.asStateFlow()

    private fun changed() {
        _stateChanges.update { it + 1 }
    }

    /** One pass, oldest first; the list is re-read after each send. */
    suspend fun flush() {
        while (true) {
            if (state.compareAndSet(STATE_IDLE, STATE_RUNNING)) break
            // A pass is running: don't wait or start a second one, just request a rerun (one extra
            // pass covers any number of concurrent requests). If the pass ended between the two
            // CAS calls (RUNNING → IDLE), the request would be lost, so loop and take IDLE ourselves.
            if (state.compareAndSet(STATE_RUNNING, STATE_RERUN) || state.load() == STATE_RERUN) return
        }
        // True if we left via our own successful RUNNING → IDLE transition: ownership may already
        // belong to the next flush(), and finally must not overwrite it.
        var settled = false
        try {
            while (true) {
                val id = store.pendingOldestFirst().firstOrNull()
                if (id == null) {
                    if (state.compareAndSet(STATE_RUNNING, STATE_IDLE)) {
                        settled = true
                        return
                    }
                    state.store(STATE_RUNNING)
                    continue
                }
                onPicked(id)
                // The claim is atomic: a report deleted or no longer pending since the pick is
                // skipped, and the transport never sees it.
                val current = store.claimForSending(id) ?: continue
                changed()
                val outcome = try {
                    transport.deliver(id, store.packagePath(id), current.size, current.sha256)
                } catch (e: CancellationException) {
                    // Cancellation: the package must not stay stuck in `sending` until restart.
                    // NonCancellable, or writing the state would itself throw CancellationException.
                    // runCatching, so a failing markFailed can't replace the original cancellation.
                    withContext(NonCancellable) { runCatching { store.markFailed(id, "cancelled") } }
                    changed()
                    throw e
                } catch (e: Exception) {
                    DeliveryOutcome.Failed(e.message ?: e::class.simpleName ?: "error")
                }
                when (outcome) {
                    is DeliveryOutcome.Delivered -> {
                        store.markSent(id)
                        changed()
                    }
                    // A final rejection affects only this package; the channel is alive, so go on.
                    // markRejected removes the report from candidates until "Send again".
                    is DeliveryOutcome.Rejected -> {
                        store.markRejected(id, outcome.reason)
                        changed()
                    }
                    is DeliveryOutcome.Failed -> {
                        store.markFailed(id, outcome.error)
                        changed()
                        // A failure stops the whole pass; any pending rerun request for this
                        // connection is pointless and is dropped by this return.
                        return
                    }
                }
            }
        } finally {
            // A normal exit already set the state (settled == true). On an exception (including
            // cancellation) or a failure stop, reset it, or the queue would stay RUNNING/RERUN
            // forever and every later flush() would think it busy.
            if (!settled) state.store(STATE_IDLE)
        }
    }

    /** Runs a pass on every transition to connected; marks disconnected when collection ends. */
    fun launchIn(scope: CoroutineScope, connected: Flow<Boolean>): Job = scope.launch {
        try {
            connected.distinctUntilChanged().collect { isConnected ->
                connectedFlag.store(if (isConnected) 1 else 0)
                if (isConnected) runFlushCatching()
            }
        } finally {
            connectedFlag.store(0)
        }
    }

    /** Sends a new report right away if the channel is already open. */
    fun onReportAdded(scope: CoroutineScope) {
        if (connectedFlag.load() == 1) scope.launch { runFlushCatching() }
    }

    /** `ReportStore` can throw (disk, corrupt state); that must not crash the connection
     *  collector or the caller of [onReportAdded]. */
    private suspend fun runFlushCatching() {
        try {
            flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("ReportQueue.flush failed: ${e.message ?: e::class.simpleName ?: "error"}", e)
        }
    }

    private companion object {
        const val STATE_IDLE = 0
        const val STATE_RUNNING = 1
        const val STATE_RERUN = 2
    }
}
