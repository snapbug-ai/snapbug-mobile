package io.snapbug.reportpackage

import kotlinx.io.files.Path
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A regular zip built by the standard library is not a valid package: it uses compression and flags. */
class JavaZipRejectedTest {

    private val dir = newTempDir()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    @Test
    fun `a deflated zip from java is rejected`() {
        val file = File(Path(dir, "java.snapbug").toString())
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(ManifestJson.encode(sampleManifest()))
            zip.closeEntry()
        }
        val e = assertFailsWith<InvalidPackageException> { ReportPackageReader().verify(Path(file.path)) }
        assertEquals(InvalidPackageReason.UNSUPPORTED_ENTRY, e.reason)
    }
}
