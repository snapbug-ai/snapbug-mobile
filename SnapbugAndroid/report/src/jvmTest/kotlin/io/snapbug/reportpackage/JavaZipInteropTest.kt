package io.snapbug.reportpackage

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Пакет — обычный zip: его открывает любой распаковщик, не только наш читатель. */
class JavaZipInteropTest {

    private val dir = newTempDir()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    @Test
    fun `java zip reads what we write`() {
        val written = writeSamplePackage(dir, videoBytes = 150_000)
        ZipFile(File(written.path.toString())).use { zip ->
            val entries = zip.entries().toList()
            assertEquals(listOf("manifest.json", "thumb.jpg", "screenshots/0.jpg", "video.mp4"), entries.map { it.name })
            entries.forEach { assertEquals(ZipEntry.STORED, it.method, it.name) }
            val video = zip.getInputStream(zip.getEntry("video.mp4")).readBytes()
            assertContentEquals(ByteArray(150_000) { (it % 251).toByte() }, video)
            val manifest = ManifestJson.decode(zip.getInputStream(zip.getEntry("manifest.json")).readBytes())
            assertEquals(written.manifest, manifest)
        }
    }
}
