package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.PackageDigest
import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectRoomGuardTest {
    private val dir = newTempDir()
    private val temp = Path(dir, "tmp").also { SystemFileSystem.createDirectories(it) }

    @AfterTest fun cleanup() = dir.deleteRecursively()

    private val pkg: Path = ReportPackageWriter().write(
        ReportManifest(reportId = "r1", createdAtMs = 5, source = ReportSource.RECORDER_APP, description = "d", projectId = "p1"),
        listOf(PackageEntry.FromBytes("screenshots/0.jpg", byteArrayOf(1, 2, 3)), PackageEntry.FromBytes("context/device.json", "{}".encodeToByteArray())),
        Path(dir, "r1.snapbug"),
    ).path
    private val digest = PackageDigest.of(pkg)

    private class Sent(val pkg: Path, val size: Long, val sha256: String, val projectId: String?, val shot: ByteArray?)

    private suspend fun send(projectRoom: String?, currentRoom: String?): Sent =
        deliverForPairing(pkg, digest.size, digest.sha256, projectRoom, currentRoom, SystemFileSystem, temp) { p, size, sha ->
            val out = Path(dir, "x-${p.name}-${size}").also { SystemFileSystem.createDirectories(it) }
            val manifest = ReportPackageReader().extract(p, out) { it.replace('/', '_') }
            Sent(p, size, sha, manifest.projectId, Path(out, "screenshots_0.jpg").readBytes())
        }

    @Test
    fun `the desktop the project was picked for gets the stored package as is`() = runTest {
        val sent = send(projectRoom = "111111", currentRoom = "111111")
        assertEquals(pkg, sent.pkg)
        assertEquals(digest.sha256, sent.sha256)
        assertEquals("p1", sent.projectId)
    }

    @Test
    fun `a package without a pick is never touched`() = runTest {
        assertEquals(pkg, send(projectRoom = null, currentRoom = "222222").pkg)
    }

    @Test
    fun `another desktop gets a copy without the project while the stored package stays`() = runTest {
        val sent = send(projectRoom = "111111", currentRoom = "222222")
        assertNull(sent.projectId)
        assertContentEquals(byteArrayOf(1, 2, 3), sent.shot)
        assertEquals(PackageDigest.of(Path(dir, "r1.snapbug")), digest, "the stored package is immutable")
        assertTrue(sent.sha256 != digest.sha256)
        assertEquals("p1", ReportPackageReader().readManifest(pkg).projectId)
        assertFalse(SystemFileSystem.list(temp).any(), "the copy is deleted after delivery")
    }
}
