package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.Annotation
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.flow.ProjectRef

/** No-op twin of the live `SnapbugReports`: same public API, nothing is built, stored or sent. */
object SnapbugReports {

    /** Always `null`; a value set here is dropped. */
    var reportType: ReportType?
        get() = null
        set(@Suppress("UNUSED_PARAMETER") value) {}

    /** Always `null`; a value set here is dropped. */
    var project: ProjectRef?
        get() = null
        set(@Suppress("UNUSED_PARAMETER") value) {}

    sealed interface Result {
        data class Saved(val reportId: String) : Result

        data class Failed(val reason: String) : Result
    }

    /** Builds nothing and touches no file: always [Result.Failed]. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun submit(
        description: String,
        screenshots: List<ByteArray> = emptyList(),
        annotations: List<Annotation> = emptyList(),
        imageWidth: Int = 0,
        imageHeight: Int = 0,
        videoPath: String? = null,
        audioPath: String? = null,
        keyPositionsMs: List<Long> = emptyList(),
        app: AppInfo? = null,
    ): Result = Result.Failed(NO_OP_REASON)

    private const val NO_OP_REASON = "snapbug no-op"
}
