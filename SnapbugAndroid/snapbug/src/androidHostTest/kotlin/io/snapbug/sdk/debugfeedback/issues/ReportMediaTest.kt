package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.reportcore.ReportState
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestFile
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportSource
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportMediaTest {

    private fun report(vararg paths: String, readable: Boolean = true) = StoredReport(
        reportId = "r1",
        state = ReportState(status = ReportStatus.SENT, size = 1, sha256 = "0".repeat(64), createdAtMs = 0),
        manifest = if (!readable) null else ReportManifest(
            reportId = "r1",
            createdAtMs = 0,
            source = ReportSource.ANDROID_SDK,
            app = AppInfo("app", "1", "1"),
            files = paths.map { ManifestFile(it, 1, "0".repeat(64)) },
        ),
        thumbnail = null,
    )

    @Test
    fun screenshotsOncePerFrame_thenVideo_thenVoice() {
        val media = reportMediaOf(
            report(
                PackagePaths.voiceClip(1),
                PackagePaths.annotatedScreenshot(1),
                PackagePaths.screenshot(1),
                PackagePaths.screenshot(0),
                PackagePaths.AUDIO,
                PackagePaths.VIDEO,
                PackagePaths.voiceClip(0),
                PackagePaths.EXTRA_LOGS,
            ),
        )
        assertEquals(
            listOf(
                ReportMedia.Screenshot(0),
                ReportMedia.Screenshot(1),
                ReportMedia.Video,
                ReportMedia.Voice(PackagePaths.AUDIO, null),
                ReportMedia.Voice(PackagePaths.voiceClip(0), 1),
                ReportMedia.Voice(PackagePaths.voiceClip(1), 2),
            ),
            media,
        )
    }

    @Test
    fun unreadableReport_hasNoMedia() {
        assertEquals(emptyList(), reportMediaOf(report(PackagePaths.VIDEO, readable = false)))
    }
}
