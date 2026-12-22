package io.snapbug.reportpackage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManifestJsonTest {

    private val sha = "a".repeat(64)

    private fun manifest() = ReportManifest(
        reportId = "fb-1-abc",
        createdAtMs = 1_727_400_000_000,
        source = ReportSource.ANDROID_SDK,
        app = AppInfo(packageName = "app.example", versionName = "1.2", versionCode = "12"),
        screen = "Checkout",
        description = "Кнопка не нажимается",
        annotations = listOf(
            ManifestAnnotation(
                screenshot = 0,
                type = "arrow",
                label = "здесь",
                geometry = ManifestGeometry(fromX = 0.1f, fromY = 0.2f, toX = 0.3f, toY = 0.4f),
            ),
        ),
        consentCategories = listOf("SCREENSHOT", "CRASH"),
        files = listOf(ManifestFile("screenshots/0.jpg", 10, sha)),
    )

    @Test
    fun `round trip keeps every field`() {
        val original = manifest()
        assertEquals(original, ManifestJson.decode(ManifestJson.encode(original)))
    }

    @Test
    fun `source is written with underscores`() {
        val text = ManifestJson.encode(manifest().copy(source = ReportSource.CHROME_EXTENSION)).decodeToString()
        assertTrue("\"source\":\"chrome_extension\"" in text, text)
    }

    @Test
    fun `unknown format version is reported as unsupported and not as a broken manifest`() {
        val text = ManifestJson.encode(manifest()).decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":2")
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(text.encodeToByteArray()) }
        assertEquals(InvalidPackageReason.UNSUPPORTED_VERSION, e.reason)
    }

    @Test
    fun `unknown keys are rejected`() {
        val text = ManifestJson.encode(manifest()).decodeToString().replaceFirst("{", "{\"extraKey\":1,")
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(text.encodeToByteArray()) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `not json is a bad manifest`() {
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(byteArrayOf(0xFF.toByte(), 0x00)) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `unsafe report id is a bad manifest`() {
        val bytes = ManifestJson.encode(manifest().copy(reportId = "../x"))
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(bytes) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `file list must use whitelisted unique paths and hex sha256`() {
        listOf(
            listOf(ManifestFile("../x", 1, sha)),
            listOf(ManifestFile("manifest.json", 1, sha)),
            listOf(ManifestFile("video.mp4", 1, sha), ManifestFile("video.mp4", 1, sha)),
            listOf(ManifestFile("video.mp4", -1, sha)),
            listOf(ManifestFile("video.mp4", 1, "A".repeat(64))),
            listOf(ManifestFile("video.mp4", 1, "abc")),
        ).forEach { files ->
            val bytes = ManifestJson.encode(manifest().copy(files = files, annotations = emptyList()))
            val e = assertFailsWith<InvalidPackageException>(files.toString()) { ManifestJson.decode(bytes) }
            assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
        }
    }

    @Test
    fun `annotation must point at a screenshot that is in the package`() {
        val bytes = ManifestJson.encode(manifest().copy(files = listOf(ManifestFile("video.mp4", 1, sha))))
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(bytes) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `annotated screenshot without its plain original is a bad manifest`() {
        val bytes = ManifestJson.encode(
            manifest().copy(
                annotations = emptyList(),
                files = listOf(ManifestFile(PackagePaths.annotatedScreenshot(0), 1, sha)),
            ),
        )
        val e = assertFailsWith<InvalidPackageException> { ManifestJson.decode(bytes) }
        assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
    }

    @Test
    fun `annotated screenshot with its plain original decodes fine`() {
        val bytes = ManifestJson.encode(
            manifest().copy(
                annotations = emptyList(),
                files = listOf(
                    ManifestFile(PackagePaths.screenshot(0), 1, sha),
                    ManifestFile(PackagePaths.annotatedScreenshot(0), 1, sha),
                ),
            ),
        )
        assertEquals(
            listOf(PackagePaths.screenshot(0), PackagePaths.annotatedScreenshot(0)),
            ManifestJson.decode(bytes).files.map { it.path },
        )
    }

    @Test
    fun `valid json of the wrong shape is a bad manifest`() {
        listOf(
            "\"x\"",
            "123",
            "[1,2]",
            "null",
            "{\"formatVersion\":{}}",
            "{\"formatVersion\":\"1\"}",
        ).forEach { jsonText ->
            val e = assertFailsWith<InvalidPackageException>(jsonText) { ManifestJson.decode(jsonText.encodeToByteArray()) }
            assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
        }
    }

    @Test
    fun `voiceClip survives the round trip and is omitted when null`() {
        val withClips = manifest().copy(
            annotations = listOf(
                ManifestAnnotation(screenshot = 0, type = "arrow", id = "ann_0_0", voiceClip = 1),
                ManifestAnnotation(screenshot = 0, type = "rect", id = "ann_0_1"),
            ),
            files = listOf(
                ManifestFile("screenshots/0.jpg", 10, sha),
                ManifestFile("voice/0.m4a", 3, sha),
                ManifestFile("voice/1.m4a", 3, sha),
            ),
        )
        val bytes = ManifestJson.encode(withClips)
        val text = bytes.decodeToString()

        assertEquals(1, Regex("\"voiceClip\"").findAll(text).count(), text)
        assertEquals(listOf(1, null), ManifestJson.decode(bytes).annotations.map { it.voiceClip })
    }

    @Test
    fun `voiceClip must point at a voice clip that is in the package`() {
        // manifest() has only screenshots/0.jpg and no voice clips.
        listOf(0, 63, 64, -1).forEach { clip ->
            val bytes = ManifestJson.encode(
                manifest().copy(annotations = listOf(ManifestAnnotation(screenshot = 0, type = "arrow", voiceClip = clip))),
            )
            val e = assertFailsWith<InvalidPackageException>("clip $clip") { ManifestJson.decode(bytes) }
            assertEquals(InvalidPackageReason.BAD_MANIFEST, e.reason)
        }
    }

    @Test
    fun reportTypeRoundTripsAndAutoIsOmitted() {
        val base = ReportManifest(reportId = "r", createdAtMs = 1, source = ReportSource.ANDROID_SDK)
        val auto = ManifestJson.encode(base).decodeToString()
        assertFalse("reportType" in auto, auto)
        val idea = base.copy(reportType = ReportType.IDEA.wire)
        assertEquals("idea", ManifestJson.decode(ManifestJson.encode(idea)).reportType)
    }

    @Test
    fun reportTypeFromWireIgnoresUnknownValues() {
        assertEquals(ReportType.BUG, ReportType.fromWire("bug"))
        assertEquals(ReportType.IDEA, ReportType.fromWire("IDEA"))
        assertNull(ReportType.fromWire("epic"))
        assertNull(ReportType.fromWire(null))
    }

    @Test
    fun projectIdRoundTripsAndNotChosenIsOmitted() {
        val base = ReportManifest(reportId = "r", createdAtMs = 1, source = ReportSource.RECORDER_APP)
        val notChosen = ManifestJson.encode(base).decodeToString()
        assertFalse("projectId" in notChosen, notChosen)
        assertNull(ManifestJson.decode(ManifestJson.encode(base)).projectId)
        val chosen = base.copy(projectId = "project_42")
        assertTrue("\"projectId\":\"project_42\"" in ManifestJson.encode(chosen).decodeToString())
        assertEquals("project_42", ManifestJson.decode(ManifestJson.encode(chosen)).projectId)
    }

    @Test
    fun runOptionsAreOmittedByDefaultAndRoundTrip() {
        val base = ReportManifest(reportId = "r", createdAtMs = 1, source = ReportSource.ANDROID_SDK)
        val plain = ManifestJson.encode(base).decodeToString()
        assertFalse("runMode" in plain, plain)
        assertFalse("verify" in plain, plain)

        val chosen = base.copy(runMode = ReportRunMode.QUICK.wire, verify = ReportVerify.NONE.wire)
        val text = ManifestJson.encode(chosen).decodeToString()
        assertTrue("\"runMode\":\"quick\"" in text, text)
        assertTrue("\"verify\":\"none\"" in text, text)
        val decoded = ManifestJson.decode(ManifestJson.encode(chosen))
        assertEquals("quick", decoded.runMode)
        assertEquals("none", decoded.verify)
    }

    @Test
    fun runOptionsFromWireIgnoreUnknownValues() {
        assertEquals(ReportRunMode.QUICK, ReportRunMode.fromWire(" Quick "))
        assertNull(ReportRunMode.fromWire("epic"))
        assertNull(ReportRunMode.fromWire(null))
        assertEquals(ReportVerify.NONE, ReportVerify.fromWire("NONE"))
        assertNull(ReportVerify.fromWire("emulator"))
        assertNull(ReportVerify.fromWire(null))
    }
}
