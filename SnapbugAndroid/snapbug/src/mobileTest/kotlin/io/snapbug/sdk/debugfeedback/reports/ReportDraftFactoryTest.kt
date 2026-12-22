package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestGeometry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import kotlinx.coroutines.test.runTest
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportDraftFactoryTest {

    @Test
    fun `arrow geometry is normalized by the image size`() {
        val arrow = Annotation.Arrow(fromX = 20f, fromY = 10f, toX = 100f, toY = 50f, label = "тут", colorArgb = 0xFFFF0000.toInt())
        val result = ReportDraftFactory.annotationsOf(listOf(arrow), screenshot = 2, imageWidth = 200, imageHeight = 100).single()
        assertEquals(2, result.screenshot)
        assertEquals("arrow", result.type)
        assertEquals("ann_2_0", result.id)
        assertEquals("тут", result.label)
        assertEquals("#FF0000", result.color)
        assertEquals(ManifestGeometry(normalized = true, fromX = 0.1f, fromY = 0.1f, toX = 0.5f, toY = 0.5f), result.geometry)
    }

    @Test
    fun `rect keeps its type and spans its size`() {
        val rect = Annotation.Rect(x = 50f, y = 25f, width = 100f, height = 50f)
        val result = ReportDraftFactory.annotationsOf(listOf(rect), screenshot = 0, imageWidth = 200, imageHeight = 100).single()
        assertEquals("rect", result.type)
        assertEquals(ManifestGeometry(normalized = true, fromX = 0.25f, fromY = 0.25f, toX = 0.75f, toY = 0.75f), result.geometry)
    }

    @Test
    fun `annotation ids are unique across screenshots`() {
        val arrow = Annotation.Arrow(fromX = 0f, fromY = 0f, toX = 1f, toY = 1f)
        val first = ReportDraftFactory.annotationsOf(listOf(arrow, arrow), screenshot = 0, imageWidth = 10, imageHeight = 10)
        val second = ReportDraftFactory.annotationsOf(listOf(arrow), screenshot = 1, imageWidth = 10, imageHeight = 10)
        val ids = (first + second).map { it.id }
        assertEquals(listOf("ann_0_0", "ann_0_1", "ann_1_0"), ids)
    }

    @Test
    fun `manifest annotations translate back to the same pixel annotations`() {
        // Power-of-two sizes: normalization and scaling back are exact in float.
        val original = listOf(
            Annotation.Arrow(fromX = 32f, fromY = 16f, toX = 128f, toY = 64f, label = "тут", colorArgb = 0xFFFF0000.toInt()),
            Annotation.Rect(x = 64f, y = 32f, width = 128f, height = 64f, label = "рамка"),
            Annotation.Blur(x = 0f, y = 0f, width = 256f, height = 128f),
            Annotation.TextLabel(x = 16f, y = 8f, text = "надпись"),
        )
        val manifest = ReportDraftFactory.annotationsOf(original, screenshot = 0, imageWidth = 256, imageHeight = 128)

        val restored = ReportDraftFactory.pixelAnnotationsOf(manifest, screenshot = 0, imageWidth = 256, imageHeight = 128)

        assertEquals(original, restored)
    }

    @Test
    fun `back translation scales to the decoded image size`() {
        val arrow = Annotation.Arrow(fromX = 32f, fromY = 16f, toX = 128f, toY = 64f)
        val manifest = ReportDraftFactory.annotationsOf(listOf(arrow), screenshot = 0, imageWidth = 256, imageHeight = 128)

        // The image was decoded at half size; the arrow points at the same spot.
        val restored = ReportDraftFactory.pixelAnnotationsOf(manifest, screenshot = 0, imageWidth = 128, imageHeight = 64)

        assertEquals(listOf<Annotation>(Annotation.Arrow(fromX = 16f, fromY = 8f, toX = 64f, toY = 32f)), restored)
    }

    @Test
    fun `back translation keeps only drawable annotations of the requested screenshot`() {
        val geometry = ManifestGeometry(normalized = true, fromX = 0.25f, fromY = 0.25f, toX = 0.5f, toY = 0.5f)
        val manifest = listOf(
            ManifestAnnotation(screenshot = 1, type = "rect", geometry = geometry),
            ManifestAnnotation(screenshot = 0, type = "rect", geometry = null),
            ManifestAnnotation(screenshot = 0, type = "circle", geometry = geometry),
            ManifestAnnotation(screenshot = 0, type = "arrow", color = "red", geometry = geometry),
        )

        val restored = ReportDraftFactory.pixelAnnotationsOf(manifest, screenshot = 0, imageWidth = 8, imageHeight = 8)

        // A broken color doesn't break the conversion: the arrow uses the default color.
        assertEquals(listOf<Annotation>(Annotation.Arrow(fromX = 2f, fromY = 2f, toX = 4f, toY = 4f)), restored)
    }

    @Test
    fun `pixel geometry is not scaled again`() {
        val manifest = listOf(
            ManifestAnnotation(
                screenshot = 0,
                type = "arrow",
                geometry = ManifestGeometry(normalized = false, fromX = 10f, fromY = 20f, toX = 30f, toY = 40f),
            ),
        )

        val restored = ReportDraftFactory.pixelAnnotationsOf(manifest, screenshot = 0, imageWidth = 1000, imageHeight = 1000)

        assertEquals(listOf<Annotation>(Annotation.Arrow(fromX = 10f, fromY = 20f, toX = 30f, toY = 40f)), restored)
    }

    @Test
    fun `new report ids are valid and distinct`() {
        val a = ReportDraftFactory.newReportId()
        val b = ReportDraftFactory.newReportId()
        assertTrue(PackagePaths.isValidReportId(a))
        assertTrue(PackagePaths.isValidReportId(b))
        assertNotEquals(a, b)
    }

    @Test
    fun `without CRASH consent there is no thread dump`() = runTest {
        var dumps = 0
        val draft = ReportDraftFactory.draft(
            reportId = "r1",
            source = ReportSource.ANDROID_SDK,
            config = DebugFeedbackConfig(),
            description = "описание",
            consentCategories = listOf(ReportDataCategory.SCREENSHOT.name),
            threadDump = { dumps++; "main thread" },
        )
        assertNull(draft.stacktrace)
        // Without consent the dump isn't even taken (not taken and then dropped).
        assertEquals(0, dumps)
        assertEquals("r1", draft.reportId)
        assertEquals("описание", draft.description)
        assertEquals(ReportSource.ANDROID_SDK, draft.source)
        assertTrue(draft.createdAtMs > 0)
    }

    @Test
    fun `with CRASH consent the thread dump is attached`() = runTest {
        var dumps = 0
        val draft = ReportDraftFactory.draft(
            reportId = "r1",
            source = ReportSource.IOS_SDK,
            config = DebugFeedbackConfig(),
            description = "",
            consentCategories = listOf(ReportDataCategory.CRASH.name),
            threadDump = { dumps++; "\"main\" prio=5\n  at Foo.bar" },
        )
        assertEquals("\"main\" prio=5\n  at Foo.bar", draft.stacktrace)
        assertEquals(1, dumps)
    }

    @Test
    fun `a blank or failing thread dump leaves the stacktrace empty`() = runTest {
        val consent = listOf(ReportDataCategory.CRASH.name)
        val blank = ReportDraftFactory.draft(
            reportId = "r1", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = consent, threadDump = { "  " },
        )
        assertNull(blank.stacktrace)
        val failing = ReportDraftFactory.draft(
            reportId = "r2", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = consent, threadDump = { error("boom") },
        )
        assertNull(failing.stacktrace)
    }

    @Test
    fun `screen comes from the provider and a failing provider leaves it empty`() = runTest {
        val named = ReportDraftFactory.draft(
            reportId = "r1", source = ReportSource.ANDROID_SDK,
            config = DebugFeedbackConfig(screenNameProvider = { "Checkout" }),
            description = "", consentCategories = emptyList(),
        )
        assertEquals("Checkout", named.screen)
        val failing = ReportDraftFactory.draft(
            reportId = "r2", source = ReportSource.ANDROID_SDK,
            config = DebugFeedbackConfig(screenNameProvider = { error("boom") }),
            description = "", consentCategories = emptyList(),
        )
        assertNull(failing.screen)
    }

    @Test
    fun `config appVersion overrides the platform versionName`() {
        val platform = AppInfo(packageName = "com.example", versionName = "1.0", versionCode = "7")
        assertEquals(
            AppInfo(packageName = "com.example", versionName = "2.0-debug", versionCode = "7"),
            ReportDraftFactory.resolveAppInfo(platform, appVersion = "2.0-debug"),
        )
        assertEquals(platform, ReportDraftFactory.resolveAppInfo(platform, appVersion = null))
        assertNull(ReportDraftFactory.resolveAppInfo(null, appVersion = "2.0"))
    }

    @Test
    fun `annotationsOf carries voiceClip`() {
        val result = ReportDraftFactory.annotationsOf(
            annotations = listOf(
                Annotation.Arrow(0f, 0f, 10f, 10f, voiceClip = 1),
                Annotation.Rect(1f, 1f, 2f, 2f),
            ),
            screenshot = 0,
            imageWidth = 100,
            imageHeight = 100,
        )
        assertEquals(listOf(1, null), result.map { it.voiceClip })
    }

    @Test
    fun `autopilot reaches the manifest only from the SDK screen`() = runTest {
        suspend fun draftFrom(source: ReportSource) = ReportDraftFactory.draft(
            reportId = "r1", source = source, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(), autopilot = { true },
        )
        assertEquals(true, draftFrom(ReportSource.ANDROID_SDK).autopilot)
        assertEquals(true, draftFrom(ReportSource.IOS_SDK).autopilot)
        // The recorder has no "Fix" from the phone, so the flag isn't sent.
        assertNull(draftFrom(ReportSource.RECORDER_APP).autopilot)
    }

    @Test
    fun `report type reaches the draft from the SDK and the recorder`() = runTest {
        suspend fun draftFrom(source: ReportSource) = ReportDraftFactory.draft(
            reportId = "r1", source = source, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(), reportType = { ReportType.IDEA },
        )
        assertEquals(ReportType.IDEA, draftFrom(ReportSource.ANDROID_SDK).reportType)
        assertEquals(ReportType.IDEA, draftFrom(ReportSource.IOS_SDK).reportType)
        assertEquals(ReportType.IDEA, draftFrom(ReportSource.RECORDER_APP).reportType)
    }

    @Test
    fun `project choice reaches the draft and is taken once`() = runTest {
        val choice = ReportProjectChoice()
        assertNull(choice.take())
        choice.set(ProjectRef("p1", "Alpha"))
        val draft = ReportDraftFactory.draft(
            reportId = "r1", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(), projectId = { choice.take()?.id },
        )
        assertEquals("p1", draft.projectId)
        assertNull(choice.take())
        val plain = ReportDraftFactory.draft(
            reportId = "r2", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(),
        )
        assertNull(plain.projectId)
    }

    @Test
    fun `a send screen opening clears both one-shot choices`() {
        reportTypeChoice.set(ReportType.BUG)
        reportProjectChoice.set(ProjectRef("p1", "Alpha"))
        resetReportChoices()
        assertNull(reportTypeChoice.get())
        assertNull(reportProjectChoice.get())
    }

    @Test
    fun `without an explicit type the draft goes out as auto`() = runTest {
        val draft = ReportDraftFactory.draft(
            reportId = "r1", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(),
        )
        assertNull(draft.reportType)
    }

    @Test
    fun `the choice is taken once and the next report starts from auto`() {
        val choice = ReportTypeChoice()
        assertNull(choice.take())
        choice.set(ReportType.IDEA)
        assertEquals(ReportType.IDEA, choice.take())
        assertNull(choice.take())
        choice.set(ReportType.BUG)
        choice.reset()
        assertNull(choice.get())
    }

    @Test
    fun `run options reach the draft only from the SDK screens`() = runTest {
        suspend fun draftFrom(source: ReportSource) = ReportDraftFactory.draft(
            reportId = "r1", source = source, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(),
            runOptions = { ReportRunOptions(ReportRunMode.QUICK, ReportVerify.NONE) },
        )
        val sdk = draftFrom(ReportSource.ANDROID_SDK)
        assertEquals(ReportRunMode.QUICK, sdk.runMode)
        assertEquals(ReportVerify.NONE, sdk.verify)
        assertEquals(ReportRunMode.QUICK, draftFrom(ReportSource.IOS_SDK).runMode)
        assertNull(draftFrom(ReportSource.RECORDER_APP).runMode)
        assertNull(draftFrom(ReportSource.RECORDER_APP).verify)
    }

    @Test
    fun `an idea never carries run options and the stale choice is still taken`() = runTest {
        val choice = ReportRunChoice()
        choice.set(ReportRunOptions(ReportRunMode.QUICK, ReportVerify.NONE))
        val idea = ReportDraftFactory.draft(
            reportId = "r1", source = ReportSource.ANDROID_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(),
            reportType = { ReportType.IDEA },
            runOptions = { choice.take() },
        )
        assertEquals(ReportType.IDEA, idea.reportType)
        assertNull(idea.runMode)
        assertNull(idea.verify)
        assertEquals(ReportRunOptions(), choice.get())

        val bug = ReportDraftFactory.draft(
            reportId = "r2", source = ReportSource.IOS_SDK, config = DebugFeedbackConfig(),
            description = "", consentCategories = emptyList(),
            reportType = { ReportType.BUG },
            runOptions = { ReportRunOptions(ReportRunMode.QUICK, ReportVerify.NONE) },
        )
        assertEquals(ReportRunMode.QUICK, bug.runMode)
        assertEquals(ReportVerify.NONE, bug.verify)
    }

    @Test
    fun `the run choice is taken once and every send screen opening clears it`() {
        val choice = ReportRunChoice()
        choice.set(ReportRunOptions(runMode = ReportRunMode.QUICK))
        assertEquals(ReportRunMode.QUICK, choice.take().runMode)
        assertEquals(ReportRunOptions(), choice.get())

        reportRunChoice.set(ReportRunOptions(verify = ReportVerify.NONE))
        resetReportChoices()
        assertEquals(ReportRunOptions(), reportRunChoice.get())
    }
}
