package io.snapbug.reportpackage

import kotlinx.io.files.Path
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * Golden package checked into the repo. Catches two things: the writer silently changed the
 * format bytes (the golden file no longer matches), and the reader stopped accepting a package
 * written earlier. The extension's TypeScript writer is checked against the same file.
 *
 * To update the golden file deliberately: `./gradlew :report:jvmTest -Dsnapbug.updateGolden=true`.
 */
class GoldenPackageTest {

    private val dir = newTempDir()
    private val goldenDir = File(System.getProperty("snapbug.goldenDir") ?: "golden")

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    private fun build(): WrittenPackage = ReportPackageWriter().write(
        manifest = ReportManifest(
            reportId = "golden-minimal",
            createdAtMs = 1_727_400_000_000,
            source = ReportSource.CHROME_EXTENSION,
            description = "golden",
            annotations = listOf(
                ManifestAnnotation(screenshot = 0, type = "arrow", geometry = ManifestGeometry(fromX = 0.25f, fromY = 0.25f, toX = 0.75f, toY = 0.75f)),
            ),
            consentCategories = listOf("SCREENSHOT"),
            web = WebInfo(pageUrl = "https://example.com/", viewportWidth = 1280, viewportHeight = 720),
        ),
        entries = listOf(
            PackageEntry.FromBytes(PackagePaths.screenshot(0), "screenshot-bytes".encodeToByteArray()),
            PackageEntry.FromBytes(PackagePaths.annotatedScreenshot(0), "annotated-bytes".encodeToByteArray()),
            PackageEntry.FromBytes(PackagePaths.THUMBNAIL, "thumb-bytes".encodeToByteArray()),
        ),
        target = Path(dir, "golden-minimal.snapbug"),
    )

    @Test
    fun `writer output matches the committed golden package`() {
        val built = build()
        val golden = File(goldenDir, "minimal.snapbug")
        val expected = File(goldenDir, "minimal.expected.json")
        if (System.getProperty("snapbug.updateGolden") == "true") {
            goldenDir.mkdirs()
            golden.writeBytes(built.path.readBytes())
            expected.writeText(ManifestJson.encode(built.manifest).decodeToString())
        }
        assertContentEquals(golden.readBytes(), built.path.readBytes(), "writer bytes drifted from golden/minimal.snapbug")
        assertEquals(ManifestJson.decode(expected.readBytes()), ReportPackageReader().verify(Path(golden.path)))
    }
}
