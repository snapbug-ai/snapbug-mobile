package io.snapbug.reportpackage

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HostileArchiveTest {

    private val dir = newTempDir()
    private val reader = ReportPackageReader()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    private class Raw(val name: String, val bytes: ByteArray)

    private fun sha(bytes: ByteArray) = Sha256Hasher().apply { update(bytes) }.hexDigest()

    /** Манифест, честно описывающий [listed], и архив из [entries] в заданном порядке. */
    private fun archive(listed: List<Raw>, entries: List<Raw>, manifestFirst: Boolean = true): Path {
        val manifest = ManifestJson.encode(sampleManifest().copy(files = listed.map { ManifestFile(it.name, it.bytes.size.toLong(), sha(it.bytes)) }))
        val all = if (manifestFirst) listOf(Raw("manifest.json", manifest)) + entries else entries + Raw("manifest.json", manifest)
        val path = Path(dir, "hostile.snapbug")
        SystemFileSystem.sink(path).buffered().use { out ->
            val zip = StoreZipWriter(out)
            all.forEach { e -> zip.addEntry(e.name, e.bytes.size.toLong(), Crc32.of(e.bytes)) { it.write(e.bytes) } }
            zip.finish()
        }
        return path
    }

    private fun assertRejected(reason: InvalidPackageReason, path: Path) {
        val e = assertFailsWith<InvalidPackageException> { reader.verify(path) }
        assertEquals(reason, e.reason, e.message)
    }

    private val video = Raw("video.mp4", byteArrayOf(1, 2, 3))

    @Test
    fun `zip slip path`() = assertRejected(InvalidPackageReason.BAD_PATH, archive(listOf(video), listOf(video, Raw("../../etc/passwd", byteArrayOf(1)))))

    @Test
    fun `absolute path`() = assertRejected(InvalidPackageReason.BAD_PATH, archive(listOf(video), listOf(Raw("/tmp/x", byteArrayOf(1)))))

    @Test
    fun `duplicate entry`() = assertRejected(InvalidPackageReason.BAD_PATH, archive(listOf(video), listOf(video, video)))

    @Test
    fun `file not listed in the manifest`() =
        assertRejected(InvalidPackageReason.MANIFEST_MISMATCH, archive(listOf(video), listOf(video, Raw("audio.m4a", byteArrayOf(5)))))

    @Test
    fun `file listed in the manifest but missing`() =
        assertRejected(InvalidPackageReason.MANIFEST_MISMATCH, archive(listOf(video, Raw("audio.m4a", byteArrayOf(5))), listOf(video)))

    @Test
    fun `content differs from the manifest sha256`() =
        assertRejected(InvalidPackageReason.CHECKSUM_MISMATCH, archive(listOf(video), listOf(Raw("video.mp4", byteArrayOf(1, 2, 4)))))

    @Test
    fun `size differs from the manifest`() =
        assertRejected(InvalidPackageReason.MANIFEST_MISMATCH, archive(listOf(video), listOf(Raw("video.mp4", byteArrayOf(1, 2)))))

    @Test
    fun `manifest is not the first entry`() =
        assertRejected(InvalidPackageReason.BAD_ORDER, archive(listOf(video), listOf(video), manifestFirst = false))

    @Test
    fun `thumbnail is not the second entry`() {
        val thumb = Raw("thumb.jpg", byteArrayOf(7))
        assertRejected(InvalidPackageReason.BAD_ORDER, archive(listOf(video, thumb), listOf(video, thumb)))
    }

    @Test
    fun `too many entries`() {
        val shots = (0 until 3).map { Raw(PackagePaths.screenshot(it), byteArrayOf(it.toByte())) }
        val path = archive(shots, shots)
        val e = assertFailsWith<InvalidPackageException> { ReportPackageReader(limits = PackageLimits(maxEntries = 3)).verify(path) }
        assertEquals(InvalidPackageReason.TOO_LARGE, e.reason)
    }

    @Test
    fun `deflate method flag is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        bytes[8] = 8 // метод записи manifest.json: DEFLATE
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.UNSUPPORTED_ENTRY, path)
    }

    @Test
    fun `data descriptor flag is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        bytes[6] = 0x08 // флаг «размеры в дескрипторе после данных»
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.UNSUPPORTED_ENTRY, path)
    }

    @Test
    fun `central directory that disagrees with local headers is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        // Смещение последней центральной записи смотрит не туда (последние 4 байта перед именем).
        val eocd = bytes.size - 22
        val centralStart = u32(bytes, eocd + 16).toInt()
        val secondCentral = centralStart + 46 + "manifest.json".length
        bytes[secondCentral + 42] = (bytes[secondCentral + 42] + 1).toByte()
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.CORRUPT_STRUCTURE, path)
    }

    @Test
    fun `symlink attribute in the central directory is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        val eocd = bytes.size - 22
        val centralStart = u32(bytes, eocd + 16).toInt()
        bytes[centralStart + 41] = 0xA0.toByte() // старший байт external attributes: S_IFLNK (0xA000 << 16)
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.UNSUPPORTED_ENTRY, path)
    }

    @Test
    fun `second entry that is not thumb jpg gives BAD_ORDER in readThumbnail`() {
        val thumb = Raw("thumb.jpg", byteArrayOf(7))
        val path = archive(listOf(video, thumb), listOf(video, thumb))
        val e = assertFailsWith<InvalidPackageException> { reader.readThumbnail(path) }
        assertEquals(InvalidPackageReason.BAD_ORDER, e.reason, e.message)
    }

    @Test
    fun `thumbnail content that differs from the manifest is rejected by readThumbnail`() {
        val thumbListed = Raw("thumb.jpg", byteArrayOf(7, 7))
        val thumbActual = Raw("thumb.jpg", byteArrayOf(7, 8))
        val path = archive(listOf(thumbListed, video), listOf(thumbActual, video))
        val e = assertFailsWith<InvalidPackageException> { reader.readThumbnail(path) }
        assertEquals(InvalidPackageReason.CHECKSUM_MISMATCH, e.reason, e.message)
    }

    @Test
    fun `end of central directory offset off by one`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        val eocd = bytes.size - 22
        bytes[eocd + 16] = (bytes[eocd + 16] + 1).toByte() // смещение центрального каталога, младший байт
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.CORRUPT_STRUCTURE, path)
    }

    @Test
    fun `extra central entry`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        val eocd = bytes.size - 22
        bytes[eocd + 10] = (bytes[eocd + 10] + 1).toByte() // total entries: заявлено одной больше настоящего
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.CORRUPT_STRUCTURE, path)
    }

    @Test
    fun `non zero comment length in the end of central directory is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        val eocd = bytes.size - 22
        bytes[eocd + 20] = 1 // comment length, младший байт: сам комментарий мы не дописываем
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.CORRUPT_STRUCTURE, path)
    }

    @Test
    fun `local extra field is rejected`() {
        val path = archive(listOf(video), listOf(video))
        val bytes = path.readBytes()
        bytes[28] = 1 // extra field length локального заголовка manifest.json
        path.writeBytes(bytes)
        assertRejected(InvalidPackageReason.UNSUPPORTED_ENTRY, path)
    }

    @Test
    fun `non ASCII name is rejected`() {
        val path = archive(listOf(video), listOf(video, Raw("café.jpg", byteArrayOf(1))))
        assertRejected(InvalidPackageReason.BAD_PATH, path)
    }

    private fun u32(bytes: ByteArray, at: Int): Long =
        (0 until 4).fold(0L) { acc, i -> acc or ((bytes[at + i].toLong() and 0xFF) shl (8 * i)) }
}
