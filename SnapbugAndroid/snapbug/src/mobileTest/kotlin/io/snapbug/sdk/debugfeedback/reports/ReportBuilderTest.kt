package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackageLimits
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.consent.CollectedFile
import io.snapbug.sdk.plugins.debugfeedback.DebugFeedbackFiles
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportBuilderTest {
    private val dir = newTempDir()
    private val inputs = Path(dir, "inputs").also { SystemFileSystem.createDirectories(it) }
    private val store = ReportStore(Path(dir, "reports"))
    private val builder = ReportBuilder(store)

    @AfterTest fun cleanup() = dir.deleteRecursively()

    private fun input(name: String, bytes: ByteArray) = Path(inputs, name).apply { writeBytes(bytes) }

    private fun paths(reportId: String): Set<String> =
        ReportPackageReader().verify(store.packagePath(reportId)).files.map { it.path }.toSet()

    private fun draft(
        consent: List<ReportDataCategory> = emptyList(),
        stacktrace: String? = "trace",
        extras: List<CollectedFile> = emptyList(),
        temporary: List<Path> = emptyList(),
        thumbnail: ByteArray? = byteArrayOf(1),
        description: String = "описание",
        projectId: String? = null,
        runMode: ReportRunMode? = null,
        verify: ReportVerify? = null,
    ) = ReportDraft(
        projectId = projectId,
        runMode = runMode,
        verify = verify,
        reportId = "r1",
        createdAtMs = 5,
        source = ReportSource.ANDROID_SDK,
        description = description,
        screenshots = listOf(DraftScreenshot(input("s0.jpg", byteArrayOf(0)), input("s0a.jpg", byteArrayOf(0, 1)))),
        annotations = listOf(ManifestAnnotation(screenshot = 0, type = "arrow")),
        consentCategories = consent.map { it.name },
        timelineJson = "[]",
        deviceContextJson = "{}",
        stacktrace = stacktrace,
        extraFiles = extras,
        thumbnail = thumbnail,
        temporaryFiles = temporary,
    )

    @Test
    fun `run options land in the manifest only when chosen`() = runTest {
        store.open()
        assertIs<BuildResult.Built>(builder.build(draft(runMode = ReportRunMode.QUICK, verify = ReportVerify.NONE)))
        val m = store.list().reports.single().manifest!!
        assertEquals("quick", m.runMode)
        assertEquals("none", m.verify)

        val other = ReportStore(Path(dir, "reports3")).also { it.open() }
        assertIs<BuildResult.Built>(ReportBuilder(other).build(draft()))
        val d = other.list().reports.single().manifest!!
        assertNull(d.runMode)
        assertNull(d.verify)
    }

    @Test
    fun `project id from the draft lands in the manifest and is absent otherwise`() = runTest {
        store.open()
        assertIs<BuildResult.Built>(builder.build(draft(projectId = "p1")))
        assertEquals("p1", store.list().reports.single().manifest!!.projectId)
    }

    @Test
    fun `a package naming a project records the desktop it was picked for and others record none`() = runTest {
        val paired = ReportBuilder(store, pairingRoom = { "111111" })
        store.open()
        assertIs<BuildResult.Built>(paired.build(draft(projectId = "p1")))
        assertEquals("111111", store.state("r1")!!.projectRoom)

        val other = ReportStore(Path(dir, "reports2")).also { it.open() }
        assertIs<BuildResult.Built>(ReportBuilder(other, pairingRoom = { "111111" }).build(draft()))
        assertNull(other.state("r1")!!.projectRoom)
    }

    @Test
    fun `built package is stored as pending and holds the draft`() = runTest {
        store.open()
        val result = builder.build(draft(consent = listOf(ReportDataCategory.SCREENSHOT)))
        assertIs<BuildResult.Built>(result)
        val listed = store.list().reports.single()
        assertEquals(ReportStatus.PENDING, listed.state.status)
        assertEquals("описание", listed.manifest!!.description)
        assertEquals(
            setOf(
                PackagePaths.THUMBNAIL, PackagePaths.screenshot(0), PackagePaths.annotatedScreenshot(0),
                PackagePaths.TIMELINE, PackagePaths.DEVICE_CONTEXT,
            ),
            paths("r1"),
        )
    }

    @Test
    fun `without CRASH consent there is no stacktrace`() = runTest {
        store.open()
        builder.build(draft(consent = emptyList()))
        assertFalse(PackagePaths.STACKTRACE in paths("r1"))
    }

    @Test
    fun `with CRASH consent the stacktrace is packed`() = runTest {
        store.open()
        builder.build(draft(consent = listOf(ReportDataCategory.CRASH)))
        assertTrue(PackagePaths.STACKTRACE in paths("r1"))
    }

    @Test
    fun `extra files are packed only with their consent category`() = runTest {
        store.open()
        val extras = listOf(
            CollectedFile(DebugFeedbackFiles.ANALYTICS, input("a.json", byteArrayOf(1)).toString()),
            CollectedFile(DebugFeedbackFiles.NETWORK, input("n.json", byteArrayOf(2)).toString()),
            CollectedFile(DebugFeedbackFiles.LOGS, input("l.txt", byteArrayOf(3)).toString()),
            CollectedFile(DebugFeedbackFiles.PREFS, input("p.json", byteArrayOf(4)).toString()),
        )
        builder.build(draft(consent = listOf(ReportDataCategory.ANALYTICS, ReportDataCategory.NETWORK_BODIES), extras = extras))
        val packed = paths("r1")
        assertTrue(PackagePaths.EXTRA_ANALYTICS in packed)
        assertTrue(PackagePaths.EXTRA_NETWORK in packed)
        assertFalse(PackagePaths.EXTRA_LOGS in packed)
        assertFalse(PackagePaths.EXTRA_PREFS in packed)
    }

    @Test
    fun `logs and shared prefs consent packs their extra files`() = runTest {
        store.open()
        val extras = listOf(
            CollectedFile(DebugFeedbackFiles.ANALYTICS, input("a.json", byteArrayOf(1)).toString()),
            CollectedFile(DebugFeedbackFiles.NETWORK, input("n.json", byteArrayOf(2)).toString()),
            CollectedFile(DebugFeedbackFiles.LOGS, input("l.txt", byteArrayOf(3)).toString()),
            CollectedFile(DebugFeedbackFiles.PREFS, input("p.json", byteArrayOf(4)).toString()),
        )
        builder.build(draft(consent = listOf(ReportDataCategory.LOGS, ReportDataCategory.SHARED_PREFS), extras = extras))
        val packed = paths("r1")
        assertTrue(PackagePaths.EXTRA_LOGS in packed)
        assertTrue(PackagePaths.EXTRA_PREFS in packed)
        assertFalse(PackagePaths.EXTRA_ANALYTICS in packed)
        assertFalse(PackagePaths.EXTRA_NETWORK in packed)
    }

    @Test
    fun `extra file pointing at a missing path is skipped instead of failing the report`() = runTest {
        store.open()
        val missing = Path(inputs, "missing.json")
        val extras = listOf(CollectedFile(DebugFeedbackFiles.ANALYTICS, missing.toString()))
        val result = builder.build(draft(consent = listOf(ReportDataCategory.ANALYTICS), extras = extras))
        assertIs<BuildResult.Built>(result)
        assertFalse(PackagePaths.EXTRA_ANALYTICS in paths("r1"))
    }

    @Test
    fun `temporary files are deleted after a successful build`() = runTest {
        store.open()
        val video = input("rec.mp4", ByteArray(100))
        builder.build(draft(temporary = listOf(video)))
        assertFalse(SystemFileSystem.exists(video))
    }

    @Test
    fun `failed build keeps inputs and stores nothing and names the reason`() = runTest {
        store.open()
        val video = input("rec.mp4", ByteArray(100))
        val tiny = ReportBuilder(store, limits = PackageLimits(maxPackageBytes = 10))
        val result = tiny.build(draft(temporary = listOf(video)))
        assertIs<BuildResult.Failed>(result)
        assertTrue(result.reason.isNotBlank())
        assertTrue(SystemFileSystem.exists(video))
        assertEquals(emptyList(), store.list().reports)
        assertFalse(SystemFileSystem.exists(store.packagePath("r1")))
        assertFalse(SystemFileSystem.exists(Path(store.dir, "r1.snapbug.tmp")))
    }

    @Test
    fun `build on an unopened store fails without leaving a package or a tmp file`() = runTest {
        val freshDir = Path(dir, "unopened").also { SystemFileSystem.createDirectories(it) }
        val freshStore = ReportStore(freshDir)
        val freshBuilder = ReportBuilder(freshStore)

        val result = freshBuilder.build(draft())

        assertIs<BuildResult.Failed>(result)
        assertFalse(SystemFileSystem.exists(freshStore.packagePath("r1")))
        assertFalse(SystemFileSystem.exists(Path(freshDir, "r1.snapbug.tmp")))
    }

    @Test
    fun `unsafe reportId fails the build and writes nothing`() = runTest {
        store.open()
        val unsafe = ReportDraft(
            reportId = "../x",
            createdAtMs = 5,
            source = ReportSource.ANDROID_SDK,
        )

        val result = builder.build(unsafe)

        assertIs<BuildResult.Failed>(result)
        assertEquals(emptyList(), store.list().reports)
    }

    @Test
    fun `duplicate reportId does not overwrite the existing package`() = runTest {
        store.open()
        val first = builder.build(draft())
        assertIs<BuildResult.Built>(first)
        val stateBefore = store.state("r1")

        val second = builder.build(draft(description = "другое"))
        assertIs<BuildResult.Failed>(second)

        val listed = store.list().reports.single()
        assertEquals("описание", listed.manifest!!.description)
        assertEquals(stateBefore, store.state("r1"))
    }

    @Test
    fun `oversized thumbnail is dropped instead of failing the report`() = runTest {
        store.open()
        val small = ReportBuilder(store, limits = PackageLimits(maxThumbnailBytes = 4))
        val result = small.build(draft(consent = listOf(ReportDataCategory.SCREENSHOT), thumbnail = ByteArray(10)))
        assertIs<BuildResult.Built>(result)
        assertFalse(PackagePaths.THUMBNAIL in paths("r1"))
    }

    @Test
    fun `manifest annotations clean state and thumbnail survive the round trip`() = runTest {
        store.open()
        builder.build(draft(consent = listOf(ReportDataCategory.SCREENSHOT)))
        val listed = store.list().reports.single()
        assertEquals(listOf(0), listed.manifest!!.annotations.map { it.screenshot })
        assertNull(store.list().reports.single().state.lastError)
        assertContentEquals(byteArrayOf(1), listed.thumbnail)
    }

    @Test
    fun `without SCREENSHOT consent screenshots thumbnail and annotations are dropped but the report is still built`() = runTest {
        store.open()
        val result = builder.build(draft(consent = emptyList()))
        assertIs<BuildResult.Built>(result)
        val packed = paths("r1")
        assertFalse(PackagePaths.screenshot(0) in packed)
        assertFalse(PackagePaths.annotatedScreenshot(0) in packed)
        assertFalse(PackagePaths.THUMBNAIL in packed)
        assertEquals(emptyList(), store.list().reports.single().manifest!!.annotations)
    }

    @Test
    fun `with SCREENSHOT consent screenshots thumbnail and annotations are packed`() = runTest {
        store.open()
        val result = builder.build(draft(consent = listOf(ReportDataCategory.SCREENSHOT)))
        assertIs<BuildResult.Built>(result)
        val packed = paths("r1")
        assertTrue(PackagePaths.screenshot(0) in packed)
        assertTrue(PackagePaths.annotatedScreenshot(0) in packed)
        assertTrue(PackagePaths.THUMBNAIL in packed)
        assertEquals(listOf(0), store.list().reports.single().manifest!!.annotations.map { it.screenshot })
    }

    @Test
    fun `video and audio are packed regardless of SCREENSHOT consent`() = runTest {
        store.open()
        val video = input("rec.mp4", ByteArray(10))
        val audio = input("rec.m4a", ByteArray(5))
        val withVideoAudio = ReportDraft(
            reportId = "r1",
            createdAtMs = 5,
            source = ReportSource.ANDROID_SDK,
            consentCategories = emptyList(),
            video = video,
            audio = audio,
        )
        val result = builder.build(withVideoAudio)
        assertIs<BuildResult.Built>(result)
        val packed = paths("r1")
        assertTrue(PackagePaths.VIDEO in packed)
        assertTrue(PackagePaths.AUDIO in packed)
    }

    @Test
    fun `voice clips are packed by index regardless of SCREENSHOT consent`() = runTest {
        store.open()
        val clips = listOf(input("c0.m4a", ByteArray(3)), input("c1.m4a", ByteArray(4)))
        val result = builder.build(
            ReportDraft(reportId = "r1", createdAtMs = 5, source = ReportSource.ANDROID_SDK, voiceClips = clips),
        )
        assertIs<BuildResult.Built>(result)
        val packed = paths("r1")
        assertTrue(PackagePaths.voiceClip(0) in packed)
        assertTrue(PackagePaths.voiceClip(1) in packed)
        assertFalse(PackagePaths.AUDIO in packed)
    }

    @Test
    fun `a mark pointing past the packed clips loses its voice - not the report`() = runTest {
        store.open()
        val result = builder.build(
            ReportDraft(
                reportId = "r1",
                createdAtMs = 5,
                source = ReportSource.ANDROID_SDK,
                screenshots = listOf(DraftScreenshot(input("s0.jpg", byteArrayOf(0)))),
                annotations = listOf(
                    ManifestAnnotation(screenshot = 0, type = "arrow", voiceClip = 0),
                    ManifestAnnotation(screenshot = 0, type = "rect", voiceClip = 3),
                ),
                consentCategories = listOf(ReportDataCategory.SCREENSHOT.name),
                voiceClips = listOf(input("c0.m4a", ByteArray(3))),
            ),
        )
        assertIs<BuildResult.Built>(result)
        assertEquals(listOf(0, null), store.list().reports.single().manifest!!.annotations.map { it.voiceClip })
    }
}
