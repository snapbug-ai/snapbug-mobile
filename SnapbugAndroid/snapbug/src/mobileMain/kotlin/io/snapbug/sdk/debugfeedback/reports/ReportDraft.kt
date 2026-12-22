package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.consent.CollectedFile
import kotlinx.io.files.Path

/** Screenshot indexed by its order in [ReportDraft.screenshots]; `annotated` is the rendered copy. */
internal class DraftScreenshot(val original: Path, val annotated: Path? = null)

/**
 * Everything the source knows about the report. Consents aren't applied yet; [ReportBuilder] does that.
 * [temporaryFiles] are source files no longer needed after a successful build (temporary video
 * recording, `ReportFileCollector` files); on failure they're kept.
 */
internal class ReportDraft(
    val reportId: String,
    val createdAtMs: Long,
    val source: ReportSource,
    val app: AppInfo? = null,
    val screen: String? = null,
    val description: String = "",
    val screenshots: List<DraftScreenshot> = emptyList(),
    val annotations: List<ManifestAnnotation> = emptyList(),
    val keyPositionsMs: List<Long> = emptyList(),
    val consentCategories: List<String> = emptyList(),
    val video: Path? = null,
    val audio: Path? = null,
    /** Annotation screen voice clips; the list index is the clip index (`voice/<i>.m4a`). */
    val voiceClips: List<Path> = emptyList(),
    val timelineJson: String? = null,
    val deviceContextJson: String? = null,
    val stacktrace: String? = null,
    val extraFiles: List<CollectedFile> = emptyList(),
    val thumbnail: ByteArray? = null,
    val temporaryFiles: List<Path> = emptyList(),
    /** The "Autopilot" checkbox ([AutopilotPreference]) at send time; goes into the manifest. */
    val autopilot: Boolean? = null,
    /** "Auto · Bug · Idea" picked on the send screen ([ReportTypeChoice]); `null` = Auto. Goes into the manifest. */
    val reportType: ReportType? = null,
    /** Desktop project picked on the send screen ([ReportProjectChoice]); `null` = the desktop decides. Goes into the manifest. */
    val projectId: String? = null,
    /** "How to fix" picked on the send screen ([ReportRunChoice]); `null` = full run. Goes into the manifest. */
    val runMode: ReportRunMode? = null,
    /** "Verification" picked on the send screen ([ReportRunChoice]); `null` = the desktop decides. Goes into the manifest. */
    val verify: ReportVerify? = null,
)
