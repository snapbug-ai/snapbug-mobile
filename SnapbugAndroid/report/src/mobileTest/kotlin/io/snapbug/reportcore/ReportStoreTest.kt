package io.snapbug.reportcore

import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportStoreTest {
    private val dir = newTempDir()
    private var now = 1_000L
    private fun store(max: Long = ReportStore.DEFAULT_MAX_BYTES) = ReportStore(dir, max, clock = { now })

    @AfterTest fun cleanup() = dir.deleteRecursively()

    @Test
    fun `added package is listed with manifest thumbnail and pending state`() = runTest {
        val s = store().apply { open() }
        val written = writeReport(s, "r1", createdAt = 10)
        s.add(written)
        val listed = s.list().reports.single()
        assertEquals("r1", listed.reportId)
        assertEquals(ReportStatus.PENDING, listed.state.status)
        assertEquals(written.digest.size, listed.state.size)
        assertEquals(written.digest.sha256, listed.state.sha256)
        assertEquals(written.manifest, listed.manifest)
        assertContentEquals(byteArrayOf(7, 7, 7), listed.thumbnail)
    }

    @Test
    fun `state survives reopening`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1"); s.markSent("r1")
        val reopened = store().apply { open() }
        assertEquals(ReportStatus.SENT, reopened.state("r1")?.status)
    }

    @Test
    fun `sending becomes pending on open`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1")
        val reopened = store().apply { open() }
        assertEquals(ReportStatus.PENDING, reopened.state("r1")?.status)
    }

    @Test
    fun `package without state entry is adopted as pending with recomputed digest`() = runTest {
        val s = store().apply { open() }
        val written = writeReport(s, "orphan")          // package on disk, add() never called
        val reopened = store().apply { open() }
        val state = reopened.state("orphan")!!
        assertEquals(ReportStatus.PENDING, state.status)
        assertEquals(written.digest.size, state.size)
        assertEquals(written.digest.sha256, state.sha256)
        assertEquals(written.manifest.createdAtMs, state.createdAtMs)
    }

    @Test
    fun `state entry without package is dropped on open`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "gone"))
        SystemFileSystem.delete(s.packagePath("gone"))
        val reopened = store().apply { open() }
        assertNull(reopened.state("gone"))
    }

    @Test
    fun `leftover tmp files are swept on open`() = runTest {
        val leftover = Path(dir, "r9.snapbug.tmp").apply { writeBytes(byteArrayOf(1)) }
        store().open()
        assertFalse(SystemFileSystem.exists(leftover))
    }

    @Test
    fun `corrupt package is listed as corrupt and not removed`() = runTest {
        val s = store().apply { open() }
        Path(dir, "broken.snapbug").writeBytes(byteArrayOf(1, 2, 3))
        val reopened = store().apply { open() }
        val listed = reopened.list().reports.single { it.reportId == "broken" }
        assertTrue(listed.isCorrupt)
        assertTrue(SystemFileSystem.exists(reopened.packagePath("broken")))
        reopened.delete("broken")
        assertFalse(SystemFileSystem.exists(reopened.packagePath("broken")))
        assertNull(reopened.state("broken"))
    }

    @Test
    fun `pendingOldestFirst excludes corrupt packages but list still shows them`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "good", createdAt = 10))
        Path(dir, "broken.snapbug").writeBytes(byteArrayOf(1, 2, 3))
        val reopened = store().apply { open() }
        assertEquals(listOf("good"), reopened.pendingOldestFirst())
        val broken = reopened.list().reports.single { it.reportId == "broken" }
        assertTrue(broken.isCorrupt)
    }

    @Test
    fun `pending are returned oldest first and exclude sent`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "new", createdAt = 30))
        s.add(writeReport(s, "old", createdAt = 10))
        s.add(writeReport(s, "done", createdAt = 5))
        s.markSending("done"); s.markSent("done")
        assertEquals(listOf("old", "new"), s.pendingOldestFirst())
    }

    @Test
    fun `markFailed returns to pending counting attempts and keeping the error`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1"); s.markFailed("r1", "channel closed")
        s.markSending("r1"); s.markFailed("r1", "rejected")
        val state = s.state("r1")!!
        assertEquals(ReportStatus.PENDING, state.status)
        assertEquals(2, state.attempts)
        assertEquals("rejected", state.lastError)
    }

    @Test
    fun `markSent records the time and clears the error`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1"); s.markFailed("r1", "x")
        now = 42
        s.markSending("r1"); s.markSent("r1")
        val state = s.state("r1")!!
        assertEquals(42L, state.sentAtMs)
        assertNull(state.lastError)
    }

    @Test
    fun `files that are not packages are ignored`() = runTest {
        Path(dir, "notes.txt").writeBytes(byteArrayOf(1))
        val s = store().apply { open() }
        assertEquals(emptyList(), s.list().reports)
    }

    @Test
    fun `add before open fails and does not overwrite state json`() = runTest {
        val s1 = store().apply { open() }
        s1.add(writeReport(s1, "a"))
        val s2 = store()
        assertFailsWith<IllegalStateException> { s2.add(writeReport(s2, "a")) }
        val s3 = store().apply { open() }
        assertEquals(ReportStatus.PENDING, s3.state("a")?.status)
    }

    @Test
    fun `packagePath rejects ids that would escape the store dir`() {
        val s = store()
        for (id in listOf("../x", "a/b", "")) {
            assertFailsWith<IllegalArgumentException> { s.packagePath(id) }
        }
    }

    @Test
    fun `deleteUnlessSending refuses a report that is being sent`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1")
        assertFalse(s.deleteUnlessSending("r1"))
        assertTrue(SystemFileSystem.exists(s.packagePath("r1")))
        assertEquals(ReportStatus.SENDING, s.state("r1")?.status)
        s.markSent("r1")
        assertTrue(s.deleteUnlessSending("r1"))
        assertFalse(SystemFileSystem.exists(s.packagePath("r1")))
        assertNull(s.state("r1"))
    }

    @Test
    fun `claimForSending takes only a pending report`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        val claimed = s.claimForSending("r1")
        assertEquals(ReportStatus.SENDING, claimed?.status)
        assertEquals(ReportStatus.SENDING, s.state("r1")?.status)
        // Already sending: a second claim fails.
        assertNull(s.claimForSending("r1"))
        s.markSent("r1")
        assertNull(s.claimForSending("r1"))
        assertNull(s.claimForSending("missing"))
    }

    @Test
    fun `rejected report stays pending but is neither listed for sending nor claimable`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1", createdAt = 1))
        s.add(writeReport(s, "r2", createdAt = 2))
        s.markSending("r1"); s.markRejected("r1", "too_large")
        val state = s.state("r1")!!
        assertEquals(ReportStatus.PENDING, state.status)
        assertEquals("too_large", state.lastError)
        assertTrue(state.rejected)
        assertEquals(listOf("r2"), s.pendingOldestFirst())
        assertNull(s.claimForSending("r1"))
        // The flag survives a restart, otherwise the rejection would be forgotten with the process.
        val reopened = store().apply { open() }
        assertTrue(reopened.state("r1")!!.rejected)
        assertEquals(listOf("r2"), reopened.pendingOldestFirst())
    }

    @Test
    fun `clearRejected returns rejected reports to the queue keeping the reason`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1"); s.markRejected("r1", "too_large")
        s.clearRejected()
        val state = s.state("r1")!!
        assertFalse(state.rejected)
        assertEquals("too_large", state.lastError)
        assertEquals(listOf("r1"), s.pendingOldestFirst())
        assertEquals(ReportStatus.SENDING, s.claimForSending("r1")?.status)
    }

    @Test
    fun `clearRejected for one report leaves other rejected reports alone`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1")); s.add(writeReport(s, "r2"))
        s.markSending("r1"); s.markRejected("r1", "too_large")
        s.markSending("r2"); s.markRejected("r2", "too_large")
        s.clearRejected("r1")
        assertFalse(s.state("r1")!!.rejected)
        assertTrue(s.state("r2")!!.rejected)
        assertEquals(listOf("r1"), s.pendingOldestFirst())
    }

    @Test
    fun `temporary failure after a resend does not mark the report rejected`() = runTest {
        val s = store().apply { open() }
        s.add(writeReport(s, "r1"))
        s.markSending("r1"); s.markRejected("r1", "too_large")
        s.clearRejected()
        s.claimForSending("r1"); s.markFailed("r1", "channel closed")
        assertFalse(s.state("r1")!!.rejected)
        assertEquals(listOf("r1"), s.pendingOldestFirst())
    }

    private fun writeReport(store: ReportStore, id: String, createdAt: Long = 1): WrittenPackage =
        ReportPackageWriter().write(
            ReportManifest(reportId = id, createdAtMs = createdAt, source = ReportSource.ANDROID_SDK),
            listOf(
                PackageEntry.FromBytes(PackagePaths.THUMBNAIL, byteArrayOf(7, 7, 7)),
                PackageEntry.FromBytes(PackagePaths.TIMELINE, byteArrayOf(1, 2)),
            ),
            store.packagePath(id),
        )
}
