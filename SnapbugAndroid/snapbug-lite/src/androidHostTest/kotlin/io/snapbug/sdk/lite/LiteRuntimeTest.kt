package io.snapbug.sdk.lite

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [LiteRuntime] wiring: the 20 MB default is scaled down to [CAP_BYTES] / [PACKAGE_PAYLOAD_BYTES]
 * here (three real ~8 MB packages would make this test slow) — the eviction semantics under
 * test (oldest `pending` first, `sending` never evicted) do not depend on the absolute scale.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiteRuntimeTest {

    private val dir = newTempDir()

    @AfterTest
    fun cleanup() = deleteRecursively(dir)

    /** Same StandardTestDispatcher-on-testScheduler trick as `ReportQueueTest`: `ReportStore`
     *  does its IO on its own dispatcher, and virtual time only advances what sits on the
     *  scheduler the test itself drives. */
    private fun TestScope.store(): ReportStore = ReportStore(dir, io = StandardTestDispatcher(testScheduler))

    private class RecordingTransport(var outcome: (String) -> DeliveryOutcome = { DeliveryOutcome.Delivered("t-$it") }) : PackageTransport {
        val calls = mutableListOf<String>()
        override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome {
            calls += reportId
            return outcome(reportId)
        }
    }

    private fun writtenPackage(store: ReportStore, id: String, createdAt: Long, payloadBytes: Int = PACKAGE_PAYLOAD_BYTES): WrittenPackage =
        ReportPackageWriter().write(
            ReportManifest(reportId = id, createdAtMs = createdAt, source = ReportSource.ANDROID_SDK),
            listOf(PackageEntry.FromBytes(PackagePaths.DEVICE_CONTEXT, ByteArray(payloadBytes) { (it % 251).toByte() })),
            store.packagePath(id),
        )

    @Test
    fun `submit evicts the oldest pending package once the cap would be exceeded`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val runtime = LiteRuntime(store, ReportQueue(store, transport), this, capBytes = CAP_BYTES)

        runtime.submit(writtenPackage(store, "r1", createdAt = 1))
        runtime.submit(writtenPackage(store, "r2", createdAt = 2))
        runtime.submit(writtenPackage(store, "r3", createdAt = 3))
        advanceUntilIdle()

        // r1 is the oldest pending and alone would push the backlog over CAP_BYTES — evicted.
        assertEquals(listOf("r2", "r3"), store.pendingOldestFirst())
        assertEquals(null, store.state("r1"))
        assertEquals(ReportStatus.PENDING, store.state("r2")?.status)
        assertEquals(ReportStatus.PENDING, store.state("r3")?.status)
    }

    @Test
    fun `connecting delivers the surviving pending packages and the store ends empty`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val queue = ReportQueue(store, transport)
        val runtime = LiteRuntime(store, queue, this, capBytes = CAP_BYTES)
        val connected = MutableStateFlow(false)
        // start() keeps a collector on `connected` (and one sweeping on `stateChanges`) running
        // until cancelled — same pattern as ReportQueueTest's `launchIn` tests: hold the Job and
        // cancel it before the test ends.
        val job = runtime.start(connected)

        runtime.submit(writtenPackage(store, "r1", createdAt = 1))
        runtime.submit(writtenPackage(store, "r2", createdAt = 2))
        runtime.submit(writtenPackage(store, "r3", createdAt = 3))
        advanceUntilIdle()
        // Not connected yet — nothing should have gone out despite onReportAdded() firing.
        assertEquals(emptyList(), transport.calls)

        connected.value = true
        advanceUntilIdle()

        assertEquals(listOf("r2", "r3"), transport.calls)
        // Delivered: lite has no report list to show a SENT entry in, so sweep() removes it
        // right after the queue records the outcome — the store ends up completely empty,
        // not just "no pending left".
        assertEquals(emptyList(), store.pendingOldestFirst())
        assertEquals(emptyList(), store.list().reports)
        job.cancel()
    }

    @Test
    fun `a package alone bigger than the cap is still added, not dropped`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val warnings = mutableListOf<String>()
        val runtime = LiteRuntime(store, ReportQueue(store, transport), this, capBytes = CAP_BYTES, log = { warnings += it })

        // A single package bigger than the whole cap: nothing to evict it down to size, but
        // it must still end up in the store rather than being silently discarded.
        runtime.submit(writtenPackage(store, "huge", createdAt = 1, payloadBytes = (CAP_BYTES * 2).toInt()))

        assertTrue(store.pendingOldestFirst().contains("huge"))
        assertTrue(warnings.isNotEmpty(), "an over-cap package must be logged, not silently accepted")
    }

    @Test
    fun `sending package is never evicted — eviction moves on to the next oldest pending`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val runtime = LiteRuntime(store, ReportQueue(store, transport), this, capBytes = CAP_BYTES)

        runtime.submit(writtenPackage(store, "r1", createdAt = 1))
        runtime.submit(writtenPackage(store, "r2", createdAt = 2))
        store.markSending("r1") // oldest pending is now "in flight"

        runtime.submit(writtenPackage(store, "r3", createdAt = 3))
        advanceUntilIdle()

        // r1 (oldest, but sending) survives; r2 (next-oldest pending) is evicted instead.
        assertEquals(ReportStatus.SENDING, store.state("r1")?.status)
        assertEquals(null, store.state("r2"))
        assertEquals(ReportStatus.PENDING, store.state("r3")?.status)
    }

    @Test
    fun `submit drops a package over the server's size limit without queueing or storing it`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val warnings = mutableListOf<String>()
        val runtime = LiteRuntime(store, ReportQueue(store, transport), this, capBytes = CAP_BYTES, log = { warnings += it })

        // A fake package bigger than LiteRuntime.MAX_PACKAGE_BYTES on its own, independent of
        // the much smaller test-scaled CAP_BYTES eviction cap above.
        val huge = writtenPackage(
            store,
            "too-big",
            createdAt = 1,
            payloadBytes = (LiteRuntime.MAX_PACKAGE_BYTES + 1024).toInt(),
        )
        runtime.submit(huge)
        advanceUntilIdle()

        assertEquals(null, store.state("too-big"))
        assertEquals(emptyList(), store.pendingOldestFirst())
        assertEquals(emptyList(), store.list().reports)
        assertEquals(emptyList(), transport.calls, "an oversize package must never reach the transport")
        assertTrue(
            warnings.any { "too-big" in it },
            "expected a warning naming the dropped reportId, got: $warnings",
        )
        // The package file LiteReportWriter already wrote to the store directory before
        // submit() ran must not be left orphaned on disk.
        assertEquals(false, SystemFileSystem.exists(huge.path))
    }

    @Test
    fun `a rejected package is removed from the store and warned about, not retried`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport { DeliveryOutcome.Rejected("too_large") }
        val queue = ReportQueue(store, transport)
        val warnings = mutableListOf<String>()
        val runtime = LiteRuntime(store, queue, this, capBytes = CAP_BYTES, log = { warnings += it })
        val connected = MutableStateFlow(false)
        val job = runtime.start(connected)

        runtime.submit(writtenPackage(store, "r1", createdAt = 1))
        connected.value = true
        advanceUntilIdle()

        // Lite has no "Send again" button and no report list: a rejected report is removed
        // from the store right after the queue records the rejection, not kept pending forever.
        assertEquals(null, store.state("r1"))
        assertEquals(emptyList(), store.pendingOldestFirst())
        assertEquals(listOf("r1"), transport.calls)
        assertTrue(
            warnings.any { "r1" in it && "too_large" in it },
            "expected a warning naming the reportId and the rejection reason, got: $warnings",
        )

        // Reconnecting must not re-send a report the desktop/inbox rejected outright — there
        // is nothing left in the store to retry.
        connected.value = false
        advanceUntilIdle()
        connected.value = true
        advanceUntilIdle()

        assertEquals(listOf("r1"), transport.calls, "a rejected report must not be retried automatically")
        job.cancel()
    }

    @Test
    fun `a transient failure leaves the report pending for the next connection`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport { DeliveryOutcome.Failed("channel closed") }
        val queue = ReportQueue(store, transport)
        val runtime = LiteRuntime(store, queue, this, capBytes = CAP_BYTES)
        val connected = MutableStateFlow(false)
        val job = runtime.start(connected)

        runtime.submit(writtenPackage(store, "r1", createdAt = 1))
        connected.value = true
        advanceUntilIdle()

        // Unlike Delivered/Rejected, a transient Failed must survive sweeping — ReportQueue
        // itself is responsible for retrying it on the next connection.
        val state = store.state("r1")!!
        assertEquals(ReportStatus.PENDING, state.status)
        assertTrue(!state.rejected)
        assertEquals(listOf("r1"), store.pendingOldestFirst())
        assertEquals(listOf("r1"), transport.calls)
        job.cancel()
    }

    @Test
    fun `submitting the same reportId twice delivers exactly one package`() = runTest {
        val store = store().apply { open() }
        val transport = RecordingTransport()
        val queue = ReportQueue(store, transport)
        val runtime = LiteRuntime(store, queue, this, capBytes = CAP_BYTES)
        val connected = MutableStateFlow(false)
        val job = runtime.start(connected)

        val pkg = writtenPackage(store, "dup", createdAt = 1)
        runtime.submit(pkg)
        runtime.submit(pkg) // duplicate reportId — must be a no-op, not a second add/eviction pass
        advanceUntilIdle()
        assertEquals(1, store.list().reports.count { it.reportId == "dup" }, "exactly one stored package for \"dup\"")

        connected.value = true
        advanceUntilIdle()

        assertEquals(listOf("dup"), transport.calls, "the duplicate submit must not cause a second delivery attempt")
        job.cancel()
    }

    @Test
    fun `start sweeps a SENT or rejected leftover from a previous process`() = runTest {
        val store = store().apply { open() }
        // Simulate what a previous process left behind: one delivered, one rejected, and one
        // ordinary pending report that must NOT be touched by the leftover sweep.
        store.add(writtenPackage(store, "sent-leftover", createdAt = 1))
        store.markSending("sent-leftover"); store.markSent("sent-leftover")
        store.add(writtenPackage(store, "rejected-leftover", createdAt = 2))
        store.markSending("rejected-leftover"); store.markRejected("rejected-leftover", "too_large")
        store.add(writtenPackage(store, "ordinary-pending", createdAt = 3))

        val transport = RecordingTransport()
        val runtime = LiteRuntime(store, ReportQueue(store, transport), this, capBytes = CAP_BYTES)
        val job = runtime.start(MutableStateFlow(false))
        advanceUntilIdle()

        val remaining = store.list().reports.map { it.reportId }.toSet()
        assertEquals(setOf("ordinary-pending"), remaining)
        assertEquals(emptyList(), transport.calls, "the leftover sweep must not go through the transport")
        job.cancel()
    }

    @Test
    fun `a sweep failure is logged and does not stop delivery`() = runTest {
        val store = store().apply { open() }
        val warnings = mutableListOf<String>()

        // Seed a SENT leftover whose underlying file can never actually be deleted: a real I/O
        // failure (java.io.File.delete() returns false for a non-empty directory — see
        // kotlinx-io-core's FileSystemJvm.delete()), not a test double — ReportStore's
        // FileSystem (kotlinx.io.files.FileSystem) is a `sealed interface`, so it cannot be
        // faked/subclassed from outside kotlinx-io's own module, and ReportStore itself is a
        // final class. `createdAt = 1` (oldest) matters: `store.list()` sorts newest-first, so
        // this poisoned entry is always the LAST one `sweep()` visits — a later, healthy report
        // always gets processed (and deleted) before the exception from this one aborts the
        // rest of that sweep pass.
        val poisoned = writtenPackage(store, "poisoned", createdAt = 1)
        store.add(poisoned)
        store.markSending("poisoned"); store.markSent("poisoned")
        val poisonedPath = store.packagePath("poisoned")
        SystemFileSystem.delete(poisonedPath, mustExist = false)
        SystemFileSystem.createDirectories(poisonedPath)
        Path(poisonedPath, "block.txt").writeBytes(byteArrayOf(1))

        val transport = RecordingTransport()
        val queue = ReportQueue(store, transport)
        val runtime = LiteRuntime(store, queue, this, capBytes = CAP_BYTES, log = { warnings += it })
        val connected = MutableStateFlow(false)
        val job = runtime.start(connected)
        advanceUntilIdle()

        // The very first sweep (on start(), from stateChanges' initial value) hit the poisoned
        // leftover and failed — logged via `safeSweep`'s catch, not thrown through the collector.
        assertTrue(warnings.isNotEmpty(), "a failing sweep must be logged, not silently swallowed")
        assertTrue(job.isActive, "a sweep failure must not cancel the delivery job")

        // Delivery must keep working after that failure, exactly like any other report.
        runtime.submit(writtenPackage(store, "good", createdAt = 1_000))
        connected.value = true
        advanceUntilIdle()

        assertEquals(listOf("good"), transport.calls)
        assertEquals(null, store.state("good"), "the delivered report must still be swept despite the earlier sweep failure")
        job.cancel()
    }

    private companion object {
        const val CAP_BYTES: Long = 20L * 1024
        const val PACKAGE_PAYLOAD_BYTES: Int = 8 * 1024
    }

    private fun Path.writeBytes(bytes: ByteArray) {
        SystemFileSystem.sink(this).buffered().use { it.write(bytes) }
    }

    private fun newTempDir(): Path {
        val dir = Path(SystemTemporaryDirectory, "snapbug-lite-runtime-test-${Random.nextLong().toULong().toString(16)}")
        SystemFileSystem.createDirectories(dir)
        return dir
    }

    private fun deleteRecursively(path: Path) {
        val meta = SystemFileSystem.metadataOrNull(path) ?: return
        if (meta.isDirectory) SystemFileSystem.list(path).forEach { deleteRecursively(it) }
        SystemFileSystem.delete(path)
    }
}
