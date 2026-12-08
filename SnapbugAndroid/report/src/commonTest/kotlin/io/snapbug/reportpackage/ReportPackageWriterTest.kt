package io.snapbug.reportpackage

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportPackageWriterTest {

    private val dir = newTempDir()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    @Test
    fun `manifest lists every entry with its size and sha256`() {
        val written = writeSamplePackage(dir, videoBytes = 300_000)
        val files = written.manifest.files.associateBy { it.path }
        assertEquals(setOf("thumb.jpg", "screenshots/0.jpg", "video.mp4"), files.keys)
        assertEquals(300_000L, files.getValue("video.mp4").size)
        assertEquals(
            Sha256Hasher().apply { update(byteArrayOf(1, 2, 3, 4)) }.hexDigest(),
            files.getValue("screenshots/0.jpg").sha256,
        )
    }

    @Test
    fun `digest describes the file on disk`() {
        val written = writeSamplePackage(dir)
        assertEquals(PackageDigest.of(written.path), written.digest)
        assertEquals(SystemFileSystem.metadataOrNull(written.path)?.size, written.digest.size)
    }

    @Test
    fun `manifest goes first and thumbnail second whatever the input order`() {
        val written = writeSamplePackage(dir)
        assertEquals(listOf("manifest.json", "thumb.jpg", "screenshots/0.jpg", "video.mp4"), localEntryNames(written.path.readBytes()))
    }

    @Test
    fun `a path outside the whitelist is refused and nothing is left on disk`() {
        val target = Path(dir, "x.snapbug")
        assertFailsWith<IllegalArgumentException> {
            ReportPackageWriter().write(sampleManifest(), listOf(PackageEntry.FromBytes("../evil", byteArrayOf(1))), target)
        }
        assertFalse(SystemFileSystem.exists(target))
        assertFalse(SystemFileSystem.exists(Path(dir, "x.snapbug.tmp")))
    }

    @Test
    fun `duplicate paths are refused`() {
        assertFailsWith<IllegalArgumentException> {
            ReportPackageWriter().write(
                sampleManifest(),
                listOf(PackageEntry.FromBytes("video.mp4", byteArrayOf(1)), PackageEntry.FromBytes("video.mp4", byteArrayOf(2))),
                Path(dir, "x.snapbug"),
            )
        }
    }

    @Test
    fun `a missing input file fails the build and removes the temp file`() {
        val target = Path(dir, "x.snapbug")
        assertFailsWith<Exception> {
            ReportPackageWriter().write(sampleManifest(), listOf(PackageEntry.FromFile("video.mp4", Path(dir, "nope.mp4"))), target)
        }
        assertFalse(SystemFileSystem.exists(target))
        assertFalse(SystemFileSystem.exists(Path(dir, "x.snapbug.tmp")))
    }

    @Test
    fun `unsafe report id is refused`() {
        assertFailsWith<IllegalArgumentException> {
            ReportPackageWriter().write(sampleManifest(reportId = "../x"), emptyList(), Path(dir, "x.snapbug"))
        }
    }

    @Test
    fun `a failed rename removes the fully written temp file`() {
        val target = Path(dir, "x.snapbug")
        // Переименование падает, потому что целевой путь это непустая директория.
        SystemFileSystem.createDirectories(target)
        Path(target, "keep.txt").writeBytes(byteArrayOf(9))
        assertFailsWith<Exception> {
            ReportPackageWriter().write(sampleManifest(), listOf(PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1, 2, 3))), target)
        }
        assertFalse(SystemFileSystem.exists(Path(dir, "x.snapbug.tmp")))
        assertTrue(SystemFileSystem.exists(Path(target, "keep.txt")))
    }

    private fun assertNothingWritten(target: Path) {
        assertFalse(SystemFileSystem.exists(target))
        assertFalse(SystemFileSystem.exists(Path(target.parent!!, target.name + ".tmp")))
    }

    @Test
    fun `a thumbnail above limits maxThumbnailBytes is rejected before anything is written`() {
        val target = Path(dir, "x.snapbug")
        val writer = ReportPackageWriter(limits = PackageLimits(maxThumbnailBytes = 16))
        val e = assertFailsWith<InvalidPackageException> {
            writer.write(
                sampleManifest(),
                listOf(
                    PackageEntry.FromBytes(PackagePaths.THUMBNAIL, ByteArray(17)),
                    PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1)),
                ),
                target,
            )
        }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
        assertNothingWritten(target)
    }

    @Test
    fun `a manifest above limits maxManifestBytes is rejected before anything is written`() {
        val target = Path(dir, "x.snapbug")
        // Обычный манифест из sampleManifest() (описание, app, source) уже больше 32 байт.
        val writer = ReportPackageWriter(limits = PackageLimits(maxManifestBytes = 32))
        val e = assertFailsWith<InvalidPackageException> {
            writer.write(sampleManifest(), listOf(PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1))), target)
        }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
        assertNothingWritten(target)
    }

    @Test
    fun `a package above limits maxPackageBytes is rejected before anything is written`() {
        val target = Path(dir, "x.snapbug")
        val writer = ReportPackageWriter(limits = PackageLimits(maxPackageBytes = 100))
        val e = assertFailsWith<InvalidPackageException> {
            writer.write(sampleManifest(), listOf(PackageEntry.FromBytes(PackagePaths.VIDEO, ByteArray(1_000))), target)
        }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
        assertNothingWritten(target)
    }

    @Test
    fun `too many entries for limits maxEntries is rejected before anything is written`() {
        val target = Path(dir, "x.snapbug")
        val writer = ReportPackageWriter(limits = PackageLimits(maxEntries = 1))
        val e = assertFailsWith<InvalidPackageException> {
            writer.write(
                sampleManifest(),
                listOf(
                    PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1)),
                    PackageEntry.FromBytes(PackagePaths.AUDIO, byteArrayOf(2)),
                ),
                target,
            )
        }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
        assertNothingWritten(target)
    }

    @Test
    fun `projected package size at the boundary matches the file the writer actually produces`() {
        fun entries() = listOf(PackageEntry.FromBytes(PackagePaths.VIDEO, ByteArray(1_000) { it.toByte() }))

        val written = ReportPackageWriter().write(sampleManifest(), entries(), Path(dir, "boundary.snapbug"))
        val actualSize = requireNotNull(SystemFileSystem.metadataOrNull(written.path)).size

        val exactTarget = Path(dir, "boundary-exact.snapbug")
        val exact = ReportPackageWriter(limits = PackageLimits(maxPackageBytes = actualSize))
            .write(sampleManifest(), entries(), exactTarget)
        assertEquals(actualSize, requireNotNull(SystemFileSystem.metadataOrNull(exact.path)).size)

        val tooSmallTarget = Path(dir, "boundary-too-small.snapbug")
        val e = assertFailsWith<InvalidPackageException> {
            ReportPackageWriter(limits = PackageLimits(maxPackageBytes = actualSize - 1))
                .write(sampleManifest(), entries(), tooSmallTarget)
        }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
        assertNothingWritten(tooSmallTarget)
    }

    @Test
    fun `voice clips are packed and the annotation keeps its clip`() {
        val target = Path(dir, "v.snapbug")
        val written = ReportPackageWriter().write(
            sampleManifest().copy(annotations = listOf(ManifestAnnotation(screenshot = 0, type = "arrow", voiceClip = 0))),
            listOf(
                PackageEntry.FromBytes(PackagePaths.screenshot(0), byteArrayOf(1)),
                PackageEntry.FromBytes(PackagePaths.voiceClip(0), byteArrayOf(2, 3)),
            ),
            target,
        )
        assertEquals(
            setOf("screenshots/0.jpg", "voice/0.m4a"),
            ReportPackageReader().verify(target).files.map { it.path }.toSet(),
        )
        assertEquals(0, written.manifest.annotations.single().voiceClip)
    }
}

/** Имена локальных заголовков по порядку — без читателя, чтобы тест писателя от него не зависел. */
internal fun localEntryNames(bytes: ByteArray): List<String> {
    fun u16(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
    fun u32(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
    val names = mutableListOf<String>()
    var at = 0
    while (u32(at) == 0x04034b50L) {
        val size = u32(at + 22).toInt()
        val nameLength = u16(at + 26)
        val extraLength = u16(at + 28)
        names += bytes.copyOfRange(at + 30, at + 30 + nameLength).decodeToString()
        at += 30 + nameLength + extraLength + size
    }
    return names
}
