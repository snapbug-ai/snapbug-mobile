package io.snapbug.reportpackage

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * The "rich" package built by the extension's TypeScript writer (write-ts-fixture.mjs on top of
 * report-package.ts) is read by the strict Kotlin reader with no special-casing. The bytes of
 * golden/ts-rich.snapbug are checked on the TypeScript side; this test covers reading: manifest,
 * annotations, exponent-form floats and extraction.
 */
class TsWriterInteropTest {

    private val dir = newTempDir()
    private val goldenFile = File(File(System.getProperty("snapbug.goldenDir") ?: "golden"), "ts-rich.snapbug")
    private val reader = ReportPackageReader()

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    @Test
    fun `verify reads the manifest that the TS writer produced`() {
        val manifest = reader.verify(Path(goldenFile.path))

        assertEquals("ts-rich-1", manifest.reportId)
        assertEquals(1_727_400_000_123L, manifest.createdAtMs)
        assertEquals(ReportSource.CHROME_EXTENSION, manifest.source)
        assertEquals("Кнопка «Оплатить» не реагирует", manifest.description)
        assertEquals(listOf(0L, 1500L), manifest.keyPositionsMs)
        assertEquals(listOf("SCREENSHOT"), manifest.consentCategories)

        val web = requireNotNull(manifest.web) { "web is null" }
        assertEquals(
            WebInfo(
                pageUrl = "https://example.com/pay?x=1&y=2",
                pageTitle = "Оплата",
                note = "здесь",
                capturedAtMs = 1_727_400_000_000L,
                viewportWidth = 1440,
                viewportHeight = 900,
                imageWidth = 2880,
                imageHeight = 1800,
            ),
            web,
        )
    }

    @Test
    fun `all three annotations round trip including the exponential float`() {
        val manifest = reader.verify(Path(goldenFile.path))
        assertEquals(3, manifest.annotations.size)
        val (rect, text, arrow) = manifest.annotations

        assertEquals(
            ManifestAnnotation(
                screenshot = 0, type = "rect", id = "a1", color = "#ff0000",
                geometry = ManifestGeometry(fromX = 0f, fromY = 0f, toX = 1f, toY = 1f),
            ),
            rect,
        )
        assertEquals(
            ManifestAnnotation(
                screenshot = 1, type = "text", text = "здесь",
                geometry = ManifestGeometry(fromX = 0.1f, fromY = 0.2f, toX = 0.3f, toY = 0.4f),
            ),
            text,
        )
        // The writer emits fromX in exponent form (1e-7); the reader must accept it.
        assertEquals(
            ManifestAnnotation(
                screenshot = 1, type = "arrow",
                geometry = ManifestGeometry(fromX = 1e-7f, fromY = 0.5f, toX = 0.5f, toY = 0.5f),
            ),
            arrow,
        )
        assertEquals(1e-7f, arrow.geometry?.fromX)
    }

    @Test
    fun `files list has three entries with sha256 and sizes`() {
        val manifest = reader.verify(Path(goldenFile.path))
        val byPath = manifest.files.associateBy { it.path }
        assertEquals(setOf(PackagePaths.THUMBNAIL, PackagePaths.screenshot(0), PackagePaths.screenshot(1)), byPath.keys)
        assertEquals(5L, byPath.getValue(PackagePaths.THUMBNAIL).size)
        assertEquals(1000L, byPath.getValue(PackagePaths.screenshot(0)).size)
        assertEquals(10L, byPath.getValue(PackagePaths.screenshot(1)).size)
        byPath.values.forEach { file -> assertEquals(64, file.sha256.length, "sha256 of ${file.path}") }
    }

    @Test
    fun `extracted screenshot content matches byte for byte`() {
        val out = Path(dir, "out").also { SystemFileSystem.createDirectories(it) }
        reader.extract(Path(goldenFile.path), out) { it.substringAfterLast('/') }
        val expectedScreenshot0 = ByteArray(1000) { (it % 251).toByte() }
        val expectedScreenshot1 = ByteArray(10) { (it % 251).toByte() }
        assertContentEquals(expectedScreenshot0, Path(out, "0.jpg").readBytes())
        assertContentEquals(expectedScreenshot1, Path(out, "1.jpg").readBytes())
    }
}
