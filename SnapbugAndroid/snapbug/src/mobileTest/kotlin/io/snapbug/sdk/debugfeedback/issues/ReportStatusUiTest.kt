package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestFile
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.ReportState
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportStatusUiTest {

    private fun report(
        status: ReportStatus,
        lastError: String? = null,
        readable: Boolean = true,
        corruptState: Boolean = false,
        rejected: Boolean = false,
        files: List<String> = emptyList(),
        annotationTypes: List<String> = emptyList(),
    ) = StoredReport(
        reportId = "r1",
        state = ReportState(
            status = status,
            size = 10,
            sha256 = "0".repeat(64),
            createdAtMs = 1,
            lastError = lastError,
            corrupt = corruptState,
            rejected = rejected,
        ),
        manifest = if (readable) {
            ReportManifest(
                reportId = "r1",
                createdAtMs = 1,
                source = ReportSource.ANDROID_SDK,
                files = files.map { ManifestFile(it, 1, "0".repeat(64)) },
                annotations = annotationTypes.map { ManifestAnnotation(screenshot = 0, type = it) },
            )
        } else {
            null
        },
        thumbnail = null,
    )

    @Test
    fun `pending report without error is on device and can be resent`() {
        val pending = report(ReportStatus.PENDING)
        assertEquals(ReportBadgeKind.ON_DEVICE, reportBadge(pending).kind)
        assertNull(reportBadge(pending).detail)
        assertTrue(canResend(pending))
        assertTrue(canDelete(pending))
    }

    @Test
    fun `failed attempt shows a localized reason and never the raw error`() {
        val badge = reportBadge(report(ReportStatus.PENDING, lastError = "disk_full"))
        assertEquals(ReportBadgeKind.NOT_SENT, badge.kind)
        assertEquals(Strings.issuesFailureDiskFull, badge.detail)

        val transient = reportBadge(report(ReportStatus.PENDING, lastError = "no reply to packageOffer"))
        assertEquals(Strings.issuesFailureTransfer, transient.detail)
        assertFalse(assertNotNull(transient.detail).contains("packageOffer"))
    }

    @Test
    fun `desktop reject codes map to their reasons`() {
        assertEquals(SendFailure.TOO_LARGE, sendFailureOf("too_large"))
        assertEquals(SendFailure.DISK_FULL, sendFailureOf("disk_full"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("id_conflict"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("report_id_mismatch"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("bad_report_id"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("bad_offer"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("bad_manifest"))
        assertEquals(SendFailure.REJECTED, sendFailureOf("entry_checksum_mismatch"))
        assertEquals(SendFailure.TRANSFER, sendFailureOf("checksum_mismatch"))
        assertEquals(SendFailure.DESKTOP_ERROR, sendFailureOf("io_error"))
        assertEquals(SendFailure.DESKTOP_ERROR, sendFailureOf("internal_error"))
    }

    /** Таблица ошибок спеки: неизвестная десктопу версия формата — «обновите десктоп», а не «отклонил». */
    @Test
    fun `unsupported version asks to update the desktop`() {
        assertEquals(SendFailure.DESKTOP_OUTDATED, sendFailureOf("unsupported_version"))
        val badge = reportBadge(report(ReportStatus.PENDING, lastError = "unsupported_version", rejected = true))
        assertEquals(ReportBadgeKind.NOT_SENT, badge.kind)
        assertEquals(Strings.issuesFailureDesktopOutdated, badge.detail)
    }

    /** Сам отвергнутый отчёт больше не уходит — кнопка остаётся единственным способом повтора. */
    @Test
    fun `report rejected by the desktop keeps its reason and can be resent`() {
        val rejected = report(ReportStatus.PENDING, lastError = "too_large", rejected = true)
        val badge = reportBadge(rejected)
        assertEquals(ReportBadgeKind.NOT_SENT, badge.kind)
        assertEquals(Strings.issuesFailureTooLarge, badge.detail)
        assertTrue(canResend(rejected))
        assertTrue(canDelete(rejected))
    }

    @Test
    fun `unknown errors are a transfer failure`() {
        assertEquals(SendFailure.TRANSFER, sendFailureOf("channel stalled"))
        assertEquals(SendFailure.TRANSFER, sendFailureOf("transport changed"))
        assertEquals(SendFailure.TRANSFER, sendFailureOf("Timed out waiting for 30000 ms"))
        assertEquals(SendFailure.TRANSFER, sendFailureOf("cancelled"))
    }

    @Test
    fun `sending report can be neither deleted nor resent`() {
        val sending = report(ReportStatus.SENDING)
        assertEquals(ReportBadgeKind.SENDING, reportBadge(sending).kind)
        assertFalse(canDelete(sending))
        assertFalse(canResend(sending))
    }

    @Test
    fun `sent report is not offered for resend`() {
        val sent = report(ReportStatus.SENT)
        assertEquals(ReportBadgeKind.SENT, reportBadge(sent).kind)
        assertFalse(canResend(sent))
        assertTrue(canDelete(sent))
    }

    @Test
    fun `unreadable package is damaged and can only be deleted`() {
        val broken = report(ReportStatus.PENDING, readable = false)
        assertEquals(ReportBadgeKind.CORRUPT, reportBadge(broken).kind)
        assertFalse(canResend(broken))
        assertTrue(canDelete(broken))
    }

    @Test
    fun `package marked corrupt on open is damaged even with a readable manifest`() {
        val broken = report(ReportStatus.PENDING, corruptState = true)
        assertEquals(ReportBadgeKind.CORRUPT, reportBadge(broken).kind)
        assertFalse(canResend(broken))
    }

    @Test
    fun `report type follows the package entries`() {
        val video = report(ReportStatus.PENDING, files = listOf(PackagePaths.VIDEO))
        val screenshot = report(ReportStatus.PENDING, files = listOf(PackagePaths.screenshot(0)))
        assertTrue(isVideoReport(video))
        assertFalse(hasFirstScreenshot(video))
        assertFalse(isVideoReport(screenshot))
        assertTrue(hasFirstScreenshot(screenshot))
        assertFalse(isVideoReport(report(ReportStatus.PENDING, readable = false)))
    }

    @Test
    fun `blur is detected by the manifest annotation type`() {
        assertTrue(hasBlur(report(ReportStatus.PENDING, annotationTypes = listOf("arrow", "blur"))))
        assertTrue(hasBlur(report(ReportStatus.PENDING, annotationTypes = listOf("BLUR"))))
        assertFalse(hasBlur(report(ReportStatus.PENDING, annotationTypes = listOf("arrow", "rect", "text"))))
        assertFalse(hasBlur(report(ReportStatus.PENDING)))
        // Что скрыто в нечитаемом пакете, неизвестно — считается размытым.
        assertTrue(hasBlur(report(ReportStatus.PENDING, readable = false)))
    }

    @Test
    fun `share prefers the rendered copy`() {
        val withCopy = report(
            ReportStatus.PENDING,
            files = listOf(PackagePaths.screenshot(0), PackagePaths.annotatedScreenshot(0)),
            annotationTypes = listOf("blur"),
        )
        assertEquals(PackagePaths.annotatedScreenshot(0), shareableScreenshotPath(withCopy))
    }

    @Test
    fun `share falls back to the original only without blur`() {
        val plain = report(ReportStatus.PENDING, files = listOf(PackagePaths.screenshot(0)), annotationTypes = listOf("arrow"))
        assertEquals(PackagePaths.screenshot(0), shareableScreenshotPath(plain))
        val blurred = report(ReportStatus.PENDING, files = listOf(PackagePaths.screenshot(0)), annotationTypes = listOf("blur"))
        assertNull(shareableScreenshotPath(blurred))
    }

    @Test
    fun `nothing to share without a screenshot or a readable package`() {
        assertNull(shareableScreenshotPath(report(ReportStatus.PENDING, files = listOf(PackagePaths.VIDEO))))
        assertNull(shareableScreenshotPath(report(ReportStatus.PENDING, readable = false)))
    }
}
