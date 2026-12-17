package io.snapbug.recorder.report

import io.snapbug.annotation.AnnotationData
import io.snapbug.recorder.connection.RecorderSdkConnection
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.SnapbugReports

data class BugReport(
    val screenshots: List<ByteArray>,
    val description: String?,
    val audioPath: String? = null,
    val annotations: List<AnnotationData> = emptyList(),
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val videoPath: String? = null,
    /** Package of the captured app; `null` when unknown (no usage access, iOS, a picked image). */
    val capturedApp: String? = null,
)

enum class ReportOutcome { Sending, SavedOffline, Failed }

fun outcomeOf(result: SnapbugReports.Result, connected: Boolean): ReportOutcome = when (result) {
    is SnapbugReports.Result.Saved -> if (connected) ReportOutcome.Sending else ReportOutcome.SavedOffline
    is SnapbugReports.Result.Failed -> ReportOutcome.Failed
}

fun interface ReportSaver {
    suspend fun save(report: BugReport): ReportOutcome
}

fun RecorderSdkConnection.asReportSaver(): ReportSaver = ReportSaver { r ->
    ensureStarted()
    val result = sendBugReport(
        screenshots = r.screenshots,
        description = r.description,
        audioPath = r.audioPath,
        annotations = r.annotations,
        imageWidth = r.imageWidth,
        imageHeight = r.imageHeight,
        videoPath = r.videoPath,
        capturedApp = r.capturedApp,
    )
    // The raw reason goes to the log only; the user sees our own message.
    if (result is SnapbugReports.Result.Failed) SnapbugLogger.log("Report not saved: ${result.reason}")
    outcomeOf(result, isConnected())
}
