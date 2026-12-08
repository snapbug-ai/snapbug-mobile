package io.snapbug.reportpackage

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReportPackageReaderTest {

    private val dir = newTempDir()
    private val reader = ReportPackageReader()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    @Test
    fun `verify returns the manifest the writer produced`() {
        val written = writeSamplePackage(dir)
        assertEquals(written.manifest, reader.verify(written.path))
    }

    @Test
    fun `manifest and thumbnail are read from the head of the file`() {
        val written = writeSamplePackage(dir)
        assertEquals(written.manifest, reader.readManifest(written.path))
        assertContentEquals(byteArrayOf(9, 9), reader.readThumbnail(written.path))
    }

    @Test
    fun `no thumbnail gives null`() {
        val written = ReportPackageWriter().write(
            sampleManifest(),
            listOf(PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1))),
            Path(dir, "a.snapbug"),
        )
        assertNull(reader.readThumbnail(written.path))
    }

    @Test
    fun `readHead returns manifest and thumbnail in one pass`() {
        val written = writeSamplePackage(dir)
        val head = reader.readHead(written.path)
        assertEquals(written.manifest, head.manifest)
        assertContentEquals(reader.readThumbnail(written.path), head.thumbnail)
    }

    @Test
    fun `readHead without thumbnail gives null thumbnail`() {
        val target = Path(dir, "no-thumb.snapbug")
        val written = ReportPackageWriter().write(
            sampleManifest(), listOf(PackageEntry.FromBytes(PackagePaths.TIMELINE, byteArrayOf(1))), target,
        )
        val head = reader.readHead(written.path)
        assertEquals(written.manifest, head.manifest)
        assertNull(head.thumbnail)
    }

    @Test
    fun `extract writes every file under the mapped name`() {
        val written = writeSamplePackage(dir, videoBytes = 200_000)
        val out = Path(dir, "out").also { SystemFileSystem.createDirectories(it) }
        reader.extract(written.path, out) { path -> if (path == "screenshots/0.jpg") "screenshot.jpg" else path.substringAfterLast('/') }
        assertContentEquals(byteArrayOf(1, 2, 3, 4), Path(out, "screenshot.jpg").readBytes())
        assertContentEquals(ByteArray(200_000) { (it % 251).toByte() }, Path(out, "video.mp4").readBytes())
        assertEquals(written.manifest, ManifestJson.decode(Path(out, "manifest.json").readBytes()))
    }

    @Test
    fun `a mapping that leaves the directory is a caller error`() {
        val written = writeSamplePackage(dir)
        val out = Path(dir, "out").also { SystemFileSystem.createDirectories(it) }
        assertFailsWith<IllegalArgumentException> { reader.extract(written.path, out) { "../$it" } }
        assertFailsWith<IllegalArgumentException> { reader.extract(written.path, out) { "same" } }
    }

    @Test
    fun `a flipped byte in the video is caught by crc`() {
        val written = writeSamplePackage(dir)
        val bytes = written.path.readBytes()
        val videoStart = bytes.size - 200_000 // внутри данных video.mp4
        bytes[videoStart] = (bytes[videoStart] + 1).toByte()
        written.path.writeBytes(bytes)
        val e = assertFailsWith<InvalidPackageException> { reader.verify(written.path) }
        assertEquals(InvalidPackageReason.CHECKSUM_MISMATCH, e.reason)
    }

    @Test
    fun `trailing bytes after the archive are rejected`() {
        val written = writeSamplePackage(dir)
        written.path.writeBytes(written.path.readBytes() + byteArrayOf(0))
        val e = assertFailsWith<InvalidPackageException> { reader.verify(written.path) }
        assertEquals(InvalidPackageReason.CORRUPT_STRUCTURE, e.reason)
    }

    @Test
    fun `a truncated file is rejected`() {
        val written = writeSamplePackage(dir)
        val bytes = written.path.readBytes()
        written.path.writeBytes(bytes.copyOf(bytes.size - 10))
        val e = assertFailsWith<InvalidPackageException> { reader.verify(written.path) }
        assertEquals(InvalidPackageReason.CORRUPT_STRUCTURE, e.reason)
    }

    @Test
    fun `a package above the size limit is rejected before reading`() {
        val written = writeSamplePackage(dir)
        val small = ReportPackageReader(limits = PackageLimits(maxPackageBytes = 1_000))
        val e = assertFailsWith<InvalidPackageException> { small.verify(written.path) }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
    }

    @Test
    fun `not a zip at all`() {
        val file = Path(dir, "x.snapbug").apply { writeBytes("hello".encodeToByteArray()) }
        val e = assertFailsWith<InvalidPackageException> { reader.verify(file) }
        assertEquals(InvalidPackageReason.CORRUPT_STRUCTURE, e.reason)
    }

    @Test
    fun `verify on a directory is rejected`() {
        val sub = Path(dir, "not-a-file").also { SystemFileSystem.createDirectories(it) }
        val e = assertFailsWith<InvalidPackageException> { reader.verify(sub) }
        assertEquals(InvalidPackageReason.CORRUPT_STRUCTURE, e.reason)
    }

    @Test
    fun `oversized manifest is rejected`() {
        val written = writeSamplePackage(dir)
        val small = ReportPackageReader(limits = PackageLimits(maxManifestBytes = 16))
        val e = assertFailsWith<InvalidPackageException> { small.verify(written.path) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `oversized thumbnail is rejected by readThumbnail`() {
        val written = ReportPackageWriter().write(
            sampleManifest(),
            listOf(
                PackageEntry.FromBytes(PackagePaths.THUMBNAIL, byteArrayOf(1, 2, 3, 4, 5)),
                PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1)),
            ),
            Path(dir, "big-thumb.snapbug"),
        )
        val small = ReportPackageReader(limits = PackageLimits(maxThumbnailBytes = 4))
        val e = assertFailsWith<InvalidPackageException> { small.readThumbnail(written.path) }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
    }

    @Test
    fun `a manifest with an unsupported formatVersion is rejected by readManifest and by verify`() {
        // Патчим уже закодированный манифест напрямую: formatVersion смотрят раньше схемы,
        // и это единственное отличие "1" -> "2" (та же длина, значит и тот же размер записи).
        val patched = ManifestJson.encode(sampleManifest()).decodeToString()
            .replace("\"formatVersion\":1", "\"formatVersion\":2")
            .encodeToByteArray()
        val path = Path(dir, "future-version.snapbug")
        SystemFileSystem.sink(path).buffered().use { out ->
            val zip = StoreZipWriter(out)
            zip.addEntry(PackagePaths.MANIFEST, patched.size.toLong(), Crc32.of(patched)) { it.write(patched) }
            zip.finish()
        }
        val e1 = assertFailsWith<InvalidPackageException> { reader.readManifest(path) }
        assertEquals(InvalidPackageReason.UNSUPPORTED_VERSION, e1.reason)
        val e2 = assertFailsWith<InvalidPackageException> { reader.verify(path) }
        assertEquals(InvalidPackageReason.UNSUPPORTED_VERSION, e2.reason)
    }

    @Test
    fun `extract rejects a mapping where two entries collide case-insensitively`() {
        val written = writeSamplePackage(dir)
        val out = Path(dir, "out").also { SystemFileSystem.createDirectories(it) }
        assertFailsWith<IllegalArgumentException> {
            reader.extract(written.path, out) { path ->
                when (path) {
                    "screenshots/0.jpg" -> "A"
                    "video.mp4" -> "a"
                    else -> path.substringAfterLast('/')
                }
            }
        }
    }

    @Test
    fun `oversized thumbnail is rejected by verify too`() {
        val written = ReportPackageWriter().write(
            sampleManifest(),
            listOf(
                PackageEntry.FromBytes(PackagePaths.THUMBNAIL, byteArrayOf(1, 2, 3, 4, 5)),
                PackageEntry.FromBytes(PackagePaths.VIDEO, byteArrayOf(1)),
            ),
            Path(dir, "big-thumb-verify.snapbug"),
        )
        val small = ReportPackageReader(limits = PackageLimits(maxThumbnailBytes = 4))
        val e = assertFailsWith<InvalidPackageException> { small.verify(written.path) }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
    }
}
