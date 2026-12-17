package io.snapbug.reportcore

import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReportQueueTest {
    private val dir = newTempDir()

    @AfterTest fun cleanup() = dir.deleteRecursively()

    /**
     * `ReportStore` runs on its own `io` dispatcher, and with `runTest` virtual time
     * `advanceUntilIdle` only waits for work on the same `testScheduler`. Passing
     * `StandardTestDispatcher(testScheduler)` keeps all work in the test's queue; otherwise
     * "connecting triggers a flush" and "concurrent flushes…" race a real IO thread and get flaky.
     */
    private fun TestScope.store(): ReportStore = ReportStore(dir, io = StandardTestDispatcher(testScheduler))

    private class RecordingTransport(var outcome: (String) -> DeliveryOutcome = { DeliveryOutcome.Delivered("t-$it") }) : PackageTransport {
        val calls = mutableListOf<String>()
        override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome {
            calls += reportId
            return outcome(reportId)
        }
    }

    private suspend fun add(store: ReportStore, id: String, createdAt: Long) {
        store.add(
            ReportPackageWriter().write(
                ReportManifest(reportId = id, createdAtMs = createdAt, source = ReportSource.ANDROID_SDK),
                listOf(PackageEntry.FromBytes(PackagePaths.TIMELINE, byteArrayOf(1))),
                store.packagePath(id),
            ),
        )
    }

    @Test
    fun `flush sends pending oldest first and marks them sent`() = runTest {
        val store = store()
        store.open(); add(store, "new", 20); add(store, "old", 10)
        val transport = RecordingTransport()
        ReportQueue(store, transport).flush()
        assertEquals(listOf("old", "new"), transport.calls)
        assertEquals(ReportStatus.SENT, store.state("old")?.status)
        assertEquals(ReportStatus.SENT, store.state("new")?.status)
    }

    @Test
    fun `transport gets the stored size and sha256`() = runTest {
        val store = store()
        store.open(); add(store, "r1", 1)
        val state = store.state("r1")!!
        var seen: Pair<Long, String>? = null
        ReportQueue(store, transport = { _, _, size, sha -> seen = size to sha; DeliveryOutcome.Delivered("t") }).flush()
        assertEquals(state.size to state.sha256, seen)
    }

    @Test
    fun `failure stops the run and records the error`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1); add(store, "b", 2)
        val transport = RecordingTransport { DeliveryOutcome.Failed("channel closed") }
        ReportQueue(store, transport).flush()
        assertEquals(listOf("a"), transport.calls)
        val a = store.state("a")!!
        assertEquals(ReportStatus.PENDING, a.status)
        assertEquals("channel closed", a.lastError)
        assertEquals(ReportStatus.PENDING, store.state("b")?.status)
    }

    /**
     * A final rejection affects only one package: the channel is alive and the next report goes
     * out in the same pass. The rejected one stays pending with a reason and isn't retried.
     */
    @Test
    fun `rejection does not stop the run and keeps the report pending`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1); add(store, "b", 2)
        val transport = RecordingTransport { id ->
            if (id == "a") DeliveryOutcome.Rejected("too_large") else DeliveryOutcome.Delivered("t-$id")
        }
        ReportQueue(store, transport).flush()
        assertEquals(listOf("a", "b"), transport.calls)
        val a = store.state("a")!!
        assertEquals(ReportStatus.PENDING, a.status)
        assertEquals("too_large", a.lastError)
        assertTrue(a.rejected)
        assertEquals(ReportStatus.SENT, store.state("b")?.status)
    }

    /**
     * A rejected package is not resent on every connection, only on user request. Otherwise a
     * package of up to hundreds of MB would go through the relay on every reconnect.
     */
    @Test
    fun `rejected report is not picked again on reconnect`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val transport = RecordingTransport { DeliveryOutcome.Rejected("too_large") }
        val connected = MutableStateFlow(false)
        val job = ReportQueue(store, transport).launchIn(this, connected)
        connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a"), transport.calls)
        connected.value = false
        advanceUntilIdle()
        connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a"), transport.calls)
        assertTrue(store.state("a")!!.rejected)
        job.cancel()
    }

    /** A transient failure is not a rejection: the report is resent on the next connection. */
    @Test
    fun `temporarily failed report is retried on reconnect`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        var fail = true
        val transport = RecordingTransport { if (fail) DeliveryOutcome.Failed("channel closed") else DeliveryOutcome.Delivered("t") }
        val connected = MutableStateFlow(false)
        val job = ReportQueue(store, transport).launchIn(this, connected)
        connected.value = true
        advanceUntilIdle()
        connected.value = false
        advanceUntilIdle()
        fail = false
        connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a", "a"), transport.calls)
        assertEquals(ReportStatus.SENT, store.state("a")?.status)
        job.cancel()
    }

    /** "Send again" = clearRejected + flush: the rejected report goes out exactly once. */
    @Test
    fun `clearing rejected lets the next flush deliver the report`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        var reject = true
        val transport = RecordingTransport { if (reject) DeliveryOutcome.Rejected("too_large") else DeliveryOutcome.Delivered("t") }
        val queue = ReportQueue(store, transport)
        queue.flush()
        queue.flush()
        assertEquals(listOf("a"), transport.calls)
        reject = false
        store.clearRejected()
        queue.flush()
        assertEquals(listOf("a", "a"), transport.calls)
        assertEquals(ReportStatus.SENT, store.state("a")?.status)
    }

    /** A repeated rejection (after "Send again") marks it rejected again; the pass doesn't loop on it. */
    @Test
    fun `report rejected again after resend does not loop`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val transport = RecordingTransport { DeliveryOutcome.Rejected("too_large") }
        val queue = ReportQueue(store, transport)
        queue.flush()
        store.clearRejected()
        queue.flush()
        assertEquals(listOf("a", "a"), transport.calls)
        assertTrue(store.state("a")!!.rejected)
    }

    @Test
    fun `transport exception counts as failure and does not escape`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        ReportQueue(store, transport = { _, _, _, _ -> error("boom") }).flush()
        assertEquals("boom", store.state("a")?.lastError)
    }

    @Test
    fun `connecting triggers a flush`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val transport = RecordingTransport()
        val connected = MutableStateFlow(false)
        val job = ReportQueue(store, transport).launchIn(this, connected)
        advanceUntilIdle()
        assertEquals(emptyList(), transport.calls)
        connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a"), transport.calls)
        job.cancel()
    }

    @Test
    fun `concurrent flushes never send the same package twice`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val gate = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val queue = ReportQueue(store, transport = { id, _, _, _ -> calls += id; gate.await(); DeliveryOutcome.Delivered("t") })
        launch { queue.flush() }
        launch { queue.flush() }
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("a"), calls)
    }

    @Test
    fun `cancelling flush marks the in-flight report cancelled instead of leaving it sending`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val gate = CompletableDeferred<Unit>()
        val queue = ReportQueue(store, transport = { _, _, _, _ -> gate.await(); DeliveryOutcome.Delivered("t") })
        val job = launch { queue.flush() }
        advanceUntilIdle()
        job.cancel()
        advanceUntilIdle()
        val state = store.state("a")!!
        assertEquals(ReportStatus.PENDING, state.status)
        assertEquals("cancelled", state.lastError)
        // The cancelled pass released the queue: the next flush() works.
        gate.complete(Unit)
        queue.flush()
        assertEquals(ReportStatus.SENT, store.state("a")?.status)
    }

    @Test
    fun `a report added while a pass is running still goes out in this pass`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val gate = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val queue = ReportQueue(store, transport = { id, _, _, _ -> calls += id; gate.await(); DeliveryOutcome.Delivered("t") })
        launch { queue.flush() }
        advanceUntilIdle()
        add(store, "b", 2)
        queue.flush() // a pass is running: this call only requests a rerun and returns
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("a", "b"), calls)
    }

    /** The report list rereads the store on this signal: it must tick on `sending` and on the outcome. */
    @Test
    fun `stateChanges moves on sending and on the outcome`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1)
        val gate = CompletableDeferred<Unit>()
        val queue = ReportQueue(store, transport = { _, _, _, _ -> gate.await(); DeliveryOutcome.Delivered("t") })
        val before = queue.stateChanges.value
        launch { queue.flush() }
        advanceUntilIdle()
        val whileSending = queue.stateChanges.value
        assertTrue(whileSending > before)
        assertEquals(ReportStatus.SENDING, store.state("a")?.status)
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(queue.stateChanges.value > whileSending)
        assertEquals(ReportStatus.SENT, store.state("a")?.status)
    }

    /**
     * Deletion between pick and claim: the report is still pending and can be deleted, but the
     * transport must not get size/sha256 of a deleted package, and the pass must not stop.
     */
    @Test
    fun `a report deleted after being picked never reaches the transport`() = runTest {
        val store = store()
        store.open(); add(store, "a", 1); add(store, "b", 2)
        val transport = RecordingTransport()
        val queue = ReportQueue(store, transport)
        queue.onPicked = { id -> if (id == "a") assertTrue(store.deleteUnlessSending("a")) }
        queue.flush()
        assertEquals(listOf("b"), transport.calls)
        assertEquals(null, store.state("a"))
        assertEquals(ReportStatus.SENT, store.state("b")?.status)
    }
}
