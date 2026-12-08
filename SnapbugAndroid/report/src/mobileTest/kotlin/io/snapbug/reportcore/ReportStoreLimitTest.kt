package io.snapbug.reportcore

import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportStoreLimitTest {
    private val dir = newTempDir()
    private var now = 0L

    @AfterTest fun cleanup() = dir.deleteRecursively()

    @Test
    fun `over the limit the oldest sent are deleted first`() = runTest {
        val probe = ReportStore(dir, clock = { now }).apply { open() }
        val size = writeReport(probe, "probe").digest.size
        probe.delete("probe")
        // Помещаются ровно два пакета.
        val s = ReportStore(dir, maxBytes = size * 2, clock = { now }).apply { open() }
        for ((i, id) in listOf("a", "b", "c").withIndex()) {
            s.add(writeReport(s, id))
            now = i.toLong() + 1
            s.markSending(id); s.markSent(id)
        }
        assertNull(s.state("a"))
        assertFalse(SystemFileSystem.exists(s.packagePath("a")))
        assertNotNull(s.state("b")); assertNotNull(s.state("c"))
    }

    @Test
    fun `pending are never deleted even far over the limit`() = runTest {
        val s = ReportStore(dir, maxBytes = 1, clock = { now }).apply { open() }
        s.add(writeReport(s, "p1")); s.add(writeReport(s, "p2"))
        s.add(writeReport(s, "done")); s.markSending("done"); s.markSent("done")
        assertNotNull(s.state("p1")); assertNotNull(s.state("p2"))
        assertNull(s.state("done"))
        assertTrue(s.list().lowSpaceWithPending)
    }

    @Test
    fun `under the limit nothing is deleted and no warning`() = runTest {
        val s = ReportStore(dir, clock = { now }).apply { open() }
        s.add(writeReport(s, "a")); s.markSending("a"); s.markSent("a")
        s.add(writeReport(s, "b"))
        assertEquals(2, s.list().reports.size)
        assertFalse(s.list().lowSpaceWithPending)
    }

    @Test
    fun `limit is applied on open`() = runTest {
        val s = ReportStore(dir, clock = { now }).apply { open() }
        s.add(writeReport(s, "a")); s.markSending("a"); s.markSent("a")
        val tight = ReportStore(dir, maxBytes = 1, clock = { now }).apply { open() }
        assertNull(tight.state("a"))
    }

    private fun writeReport(store: ReportStore, id: String): WrittenPackage =
        ReportPackageWriter().write(
            ReportManifest(reportId = id, createdAtMs = 1, source = ReportSource.ANDROID_SDK),
            listOf(PackageEntry.FromBytes(PackagePaths.TIMELINE, ByteArray(1000))),
            store.packagePath(id),
        )
}
