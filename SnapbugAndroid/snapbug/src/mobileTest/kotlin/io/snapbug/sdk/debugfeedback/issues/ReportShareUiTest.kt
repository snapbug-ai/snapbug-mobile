package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.annotation.AnnotationDataType
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestFile
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.ReportState
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportShareUiTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    private fun report(
        status: ReportStatus = ReportStatus.PENDING,
        readable: Boolean = true,
        corruptState: Boolean = false,
        files: List<String> = listOf(PackagePaths.screenshot(0)),
        blur: Boolean = false,
        consent: List<String> = emptyList(),
    ) = StoredReport(
        reportId = "r1",
        state = ReportState(status = status, size = 10, sha256 = "0".repeat(64), createdAtMs = 1, corrupt = corruptState),
        manifest = if (readable) {
            ReportManifest(
                reportId = "r1",
                createdAtMs = 1,
                source = ReportSource.ANDROID_SDK,
                files = files.map { ManifestFile(it, 1, "0".repeat(64)) },
                annotations = if (blur) {
                    listOf(ManifestAnnotation(screenshot = 0, type = AnnotationDataType.BLUR.name.lowercase()))
                } else {
                    emptyList()
                },
                consentCategories = consent,
            )
        } else {
            null
        },
        thumbnail = null,
    )

    @Test
    fun `readable report with a screenshot offers both the package and the screenshot`() {
        assertEquals(listOf(ReportShareAction.PACKAGE, ReportShareAction.SCREENSHOT), shareActions(report()))
    }

    @Test
    fun `report being sent can still be shared as a package`() {
        assertTrue(ReportShareAction.PACKAGE in shareActions(report(status = ReportStatus.SENDING)))
    }

    @Test
    fun `unreadable package offers nothing`() {
        assertEquals(emptyList<ReportShareAction>(), shareActions(report(readable = false)))
    }

    @Test
    fun `package marked corrupt in state is not shared as a package`() {
        assertFalse(ReportShareAction.PACKAGE in shareActions(report(corruptState = true)))
    }

    @Test
    fun `report without a screenshot offers only the package`() {
        assertEquals(listOf(ReportShareAction.PACKAGE), shareActions(report(files = emptyList())))
    }

    @Test
    fun `blurred report without an annotated copy offers only the package`() {
        assertEquals(listOf(ReportShareAction.PACKAGE), shareActions(report(blur = true)))
    }

    @Test
    fun `blurred report with an annotated copy offers the screenshot too`() {
        val files = listOf(PackagePaths.screenshot(0), PackagePaths.annotatedScreenshot(0))
        assertEquals(
            listOf(ReportShareAction.PACKAGE, ReportShareAction.SCREENSHOT),
            shareActions(report(files = files, blur = true)),
        )
    }

    @Test
    fun `warning lists consent categories in human words`() {
        Strings.forceRussianForTests = true
        val text = packageShareWarning(
            report(consent = listOf(ReportDataCategory.SCREENSHOT.name, ReportDataCategory.LOGS.name, ReportDataCategory.CRASH.name)),
        )

        assertTrue(text.contains("${Strings.categoryLogs}, ${Strings.categoryCrash}"), text)
        // Screenshots are named at the start of the text, so they're not in the data list.
        assertFalse(text.contains(Strings.categoryScreenshot + ","), text)
        assertFalse(text.contains(Strings.issuesShareReportBlurWarning), text)
    }

    @Test
    fun `warning without extra categories does not promise data`() {
        val text = packageShareWarning(report(consent = listOf(ReportDataCategory.SCREENSHOT.name)))
        assertEquals(Strings.issuesShareReportWarning(null), text)
    }

    @Test
    fun `unknown category is shown by its raw name`() {
        val text = packageShareWarning(report(consent = listOf("FUTURE_THING")))
        assertTrue(text.contains("FUTURE_THING"), text)
    }

    @Test
    fun `blur adds the line about the original screenshot`() {
        val text = packageShareWarning(report(blur = true))
        assertTrue(text.endsWith(Strings.issuesShareReportBlurWarning), text)
    }

    @Test
    fun `unreadable manifest counts as blurred`() {
        assertTrue(packageShareWarning(report(readable = false)).contains(Strings.issuesShareReportBlurWarning))
    }

    @Test
    fun `shared files are named sb_ with the report timestamp and tail`() {
        assertEquals("sb_1790524816264-af568c.zip", sharedPackageFileName("fb-1790524816264-af568c"))
        assertEquals("sb_1790524816264-af568c.jpg", sharedScreenshotFileName("fb-1790524816264-af568c"))
    }

    @Test
    fun `report id without the fb prefix keeps its whole name`() {
        assertEquals("sb_browser-42.zip", sharedPackageFileName("browser-42"))
    }
}
