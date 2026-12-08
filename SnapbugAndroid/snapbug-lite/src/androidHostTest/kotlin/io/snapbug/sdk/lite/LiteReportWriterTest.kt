package io.snapbug.sdk.lite

import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestGeometry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.ReportSource
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives [LiteReportWriter] against the real [ReportPackageReader] — the same contract the
 * desktop/License-Server inbox applies to any `.snapbug` package, lite's own or not.
 */
class LiteReportWriterTest {

    private val dir = newTempDir()
    private val writer = LiteReportWriter()

    @AfterTest
    fun cleanup() {
        deleteRecursively(dir)
    }

    private fun meta(screen: String? = "Checkout") = LiteMeta(
        source = ReportSource.ANDROID_SDK,
        platform = "android",
        appPackage = "app.example",
        versionName = "1.2.3",
        versionCode = "42",
        screen = screen,
        manufacturer = "Google",
        model = "Pixel 9",
        osVersion = "15",
        sdkInt = 35,
        locale = "ru-RU",
        orientation = "portrait",
    )

    @Test
    fun `written package reads back with the expected manifest`() {
        val screenshot = byteArrayOf(1, 2, 3, 4, 5)
        val written = writer.write(
            dir = dir,
            reportId = "fb-1-abc",
            createdAtMs = 1_727_400_000_000,
            description = "Кнопка не нажимается",
            screenshotPng = screenshot,
            annotatedPng = null,
            annotations = emptyList(),
            meta = meta(),
        )

        val reader = ReportPackageReader()
        val manifest = reader.readManifest(written.path)
        assertEquals("fb-1-abc", manifest.reportId)
        assertEquals("Кнопка не нажимается", manifest.description)
        assertEquals(ReportSource.ANDROID_SDK, manifest.source)
        assertEquals("app.example", manifest.app?.packageName)
        assertEquals("1.2.3", manifest.app?.versionName)
        assertEquals("42", manifest.app?.versionCode)
        assertEquals("Checkout", manifest.screen)
        // Matches the other SDKs' convention (SnapbugReports.kt): a screenshot is always
        // attached, so consentCategories must declare SCREENSHOT, never be left empty.
        assertEquals(listOf("SCREENSHOT"), manifest.consentCategories)

        // verify() runs the full structural + checksum pass a transport/inbox would run.
        reader.verify(written.path)
    }

    @Test
    fun `screenshot and device context round-trip through extract`() {
        val screenshot = byteArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0)
        val written = writer.write(
            dir = dir,
            reportId = "fb-2-xyz",
            createdAtMs = 1_000,
            description = "",
            screenshotPng = screenshot,
            annotatedPng = null,
            annotations = emptyList(),
            meta = meta(screen = null),
        )

        val extractDir = Path(SystemTemporaryDirectory, "lite-report-writer-extract-${Random.nextLong().toULong().toString(16)}")
        SystemFileSystem.createDirectories(extractDir)
        try {
            ReportPackageReader().extract(written.path, extractDir) { path ->
                when (path) {
                    PackagePaths.MANIFEST -> "manifest.json"
                    PackagePaths.screenshot(0) -> "screenshot.jpg"
                    PackagePaths.DEVICE_CONTEXT -> "device.json"
                    else -> error("unexpected entry $path")
                }
            }
            val extractedScreenshot = readBytes(Path(extractDir, "screenshot.jpg"))
            assertContentEquals(screenshot, extractedScreenshot)

            val deviceJson = readBytes(Path(extractDir, "device.json")).decodeToString()
            assertTrue("\"channel\":\"release\"" in deviceJson, "device context must carry channel=release: $deviceJson")
            assertTrue("\"platform\":\"android\"" in deviceJson, deviceJson)
            assertTrue("\"manufacturer\":\"Google\"" in deviceJson, deviceJson)
            assertTrue("\"model\":\"Pixel 9\"" in deviceJson, deviceJson)
            assertTrue("\"os_version\":\"15\"" in deviceJson, deviceJson)
            assertTrue("\"sdk\":35" in deviceJson, deviceJson)
            assertTrue("\"locale\":\"ru-RU\"" in deviceJson, deviceJson)
            assertTrue("\"orientation\":\"portrait\"" in deviceJson, deviceJson)
        } finally {
            deleteRecursively(extractDir)
        }
    }

    @Test
    fun `annotated screenshot is included only when provided`() {
        val screenshot = byteArrayOf(1)
        val annotated = byteArrayOf(2, 2)
        val written = writer.write(
            dir = dir,
            reportId = "fb-3-ann",
            createdAtMs = 1_000,
            description = "",
            screenshotPng = screenshot,
            annotatedPng = annotated,
            annotations = emptyList(),
            meta = meta(),
        )
        val manifest = ReportPackageReader().verify(written.path)
        val paths = manifest.files.map { it.path }
        assertTrue(PackagePaths.screenshot(0) in paths)
        assertTrue(PackagePaths.annotatedScreenshot(0) in paths)
    }

    @Test
    fun `device context escapes quotes and backslashes so the JSON round-trips`() {
        // A manufacturer/model string containing both a JSON-significant quote and a
        // backslash — the two characters the hand-rolled escaper in LiteReportWriter exists
        // for (see its kdoc: no kotlinx.serialization.json on this module's classpath).
        val manufacturer = "Weird\"Brand\\Inc"
        val model = "Pixel\\\"9 Pro"
        val written = writer.write(
            dir = dir,
            reportId = "fb-4-esc",
            createdAtMs = 1_000,
            description = "",
            screenshotPng = byteArrayOf(1),
            annotatedPng = null,
            annotations = emptyList(),
            meta = meta().copy(manufacturer = manufacturer, model = model),
        )

        val extractDir = Path(SystemTemporaryDirectory, "lite-report-writer-escape-${Random.nextLong().toULong().toString(16)}")
        SystemFileSystem.createDirectories(extractDir)
        try {
            ReportPackageReader().extract(written.path, extractDir) { path ->
                when (path) {
                    PackagePaths.MANIFEST -> "manifest.json"
                    PackagePaths.screenshot(0) -> "screenshot.jpg"
                    PackagePaths.DEVICE_CONTEXT -> "device.json"
                    else -> error("unexpected entry $path")
                }
            }
            val deviceJson = readBytes(Path(extractDir, "device.json")).decodeToString()
            // A real (if minimal) JSON string decode, not a substring check — proves the
            // escaping is not just "looks right" but actually parses back to the original.
            assertEquals(manufacturer, jsonStringValue(deviceJson, "manufacturer"))
            assertEquals(model, jsonStringValue(deviceJson, "model"))
            assertEquals("release", jsonStringValue(deviceJson, "channel"))

            // The rest of the package (manifest, checksums) must still be entirely valid —
            // escaping device.json's content must not disturb anything else about the package.
            ReportPackageReader().verify(written.path)
        } finally {
            deleteRecursively(extractDir)
        }
    }

    @Test
    fun `a non-empty annotations list round-trips through the manifest`() {
        val annotations = listOf(
            ManifestAnnotation(
                screenshot = 0,
                type = "arrow",
                id = "a1",
                label = "Tap here",
                text = "Кнопка не работает",
                color = "#FF0000",
                geometry = ManifestGeometry(fromX = 0.1f, fromY = 0.2f, toX = 0.3f, toY = 0.4f),
            ),
            ManifestAnnotation(screenshot = 0, type = "highlight", color = "#00FF00"),
        )
        val written = writer.write(
            dir = dir,
            reportId = "fb-5-anno",
            createdAtMs = 1_000,
            description = "",
            screenshotPng = byteArrayOf(1),
            annotatedPng = null,
            annotations = annotations,
            meta = meta(),
        )

        // verify() re-parses manifest.json from the written bytes and checks every checksum —
        // this is not just "what we passed in", it is what actually made it onto disk.
        val manifest = ReportPackageReader().verify(written.path)
        assertEquals(annotations, manifest.annotations)
    }

    /**
     * Minimal JSON string-value extractor for `context/device.json`'s content: a flat object
     * of only string and integer fields, no nesting, no arrays — just enough to decode the
     * escape sequences [LiteReportWriter] can produce (`\"`, `\\`, `\n`, `\r`, `\t`, `\u00XX`)
     * and prove they round-trip, without pulling in a JSON library this module doesn't
     * otherwise depend on (see [LiteReportWriter]'s kdoc on why).
     */
    private fun jsonStringValue(json: String, key: String): String {
        val token = "\"$key\":\""
        val start = json.indexOf(token)
        assertTrue(start >= 0, "key \"$key\" not found in $json")
        var i = start + token.length
        val out = StringBuilder()
        while (true) {
            when (val c = json[i]) {
                '"' -> return out.toString()
                '\\' -> {
                    i++
                    when (val escaped = json[i]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            out.append(json.substring(i + 1, i + 5).toInt(16).toChar())
                            i += 4
                        }
                        else -> error("unsupported escape \\$escaped in $json")
                    }
                }
                else -> out.append(c)
            }
            i++
        }
    }

    private fun newTempDir(): Path {
        val dir = Path(SystemTemporaryDirectory, "lite-report-writer-test-${Random.nextLong().toULong().toString(16)}")
        SystemFileSystem.createDirectories(dir)
        return dir
    }

    private fun readBytes(path: Path): ByteArray = SystemFileSystem.source(path).buffered().use { it.readByteArray() }

    private fun deleteRecursively(path: Path) {
        val meta = SystemFileSystem.metadataOrNull(path) ?: return
        if (meta.isDirectory) SystemFileSystem.list(path).forEach { deleteRecursively(it) }
        SystemFileSystem.delete(path)
    }
}
