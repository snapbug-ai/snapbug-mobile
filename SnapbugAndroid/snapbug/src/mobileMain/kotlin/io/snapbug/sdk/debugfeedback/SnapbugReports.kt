package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.internal.logWarning
import io.snapbug.sdk.debugfeedback.platform.generateThumbnail
import io.snapbug.sdk.debugfeedback.reports.BuildResult
import io.snapbug.sdk.debugfeedback.reports.DraftScreenshot
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import io.snapbug.sdk.debugfeedback.reports.currentReportsConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory

/**
 * Public entry point for wrapper apps: the report is built into a `.snapbug` package, stored by the
 * SDK and sent by the SDK queue when a connection is available. Saving needs no connection.
 *
 * Works only after the SDK has started (Android: `SnapbugDebugFeedbackSdk.init` or `updateConfig`
 * with `enabled = true`); before that [submit] returns [Result.Failed].
 */
object SnapbugReports {

    private const val TAG = "SnapbugReports"

    internal const val REASON_NOT_STARTED = "sdk not started"

    private const val THUMBNAIL_MAX_SIDE = 256

    /**
     * Report type for the next [submit]: [ReportType.BUG], [ReportType.IDEA] or `null` for "Auto"
     * (the desktop decides from the text and voice). One report only: [submit] takes it and the
     * value returns to `null`, so a choice never rides along with a later report. Not persisted.
     */
    var reportType: ReportType?
        get() = reportTypeChoice.get()
        set(value) = reportTypeChoice.set(value)

    /**
     * Desktop project for the next [submit], or `null` for "not chosen" (the desktop decides).
     * One report only: [submit] takes it and the value returns to `null`. Not persisted.
     */
    var project: ProjectRef?
        get() = reportProjectChoice.get()
        set(value) = reportProjectChoice.set(value)

    /**
     * Result of [submit]. [Failed.reason] is for logs and diagnostics, not for the user: it's raw
     * exception text and must not be shown as is.
     */
    sealed interface Result {
        /** The package is built and stored; the queue sends it (now or once connected). */
        data class Saved(val reportId: String) : Result

        /** The package wasn't built. */
        data class Failed(val reason: String) : Result
    }

    /**
     * Builds the report into a package and queues it for sending.
     *
     * [annotations] is the markup of the first screenshot in pixel coordinates of an
     * [imageWidth]×[imageHeight] image; without screenshots or image size it's dropped.
     * The SDK deletes [videoPath]/[audioPath] after the build regardless of the outcome, including
     * [Result.Failed]. Screenshots are written to temp files and deleted by the SDK itself.
     *
     * The wrapper app has no consent choice of its own: the package gets only what the user
     * explicitly provided (annotated screenshots, video, audio, description). Passed screenshots
     * count as explicit `SCREENSHOT` consent — without it `ReportBuilder` would drop them and the
     * markup; CRASH isn't set, so `extra` files and the thread dump aren't collected. Device
     * context and the timeline are included as for other sources.
     *
     * [app] is the app the report is about when the caller captured another app (the recorder);
     * `null` means the calling app itself.
     *
     * Exceptions don't escape (the result is [Result.Failed]); cancellation is rethrown, and temp
     * files are deleted in that case too. Once started, the build itself isn't interrupted by
     * cancellation.
     */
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
    ): Result {
        // The caller's files are our responsibility from the first line: by contract they're
        // deleted whatever the outcome.
        val temporary = mutableListOf<Path>()
        val video = videoPath?.let { Path(it) }?.also { temporary += it }
        val audio = audioPath?.let { Path(it) }?.also { temporary += it }

        val engine = ReportsRuntime.engineState.value
        if (engine == null) {
            logWarning(TAG, "report not saved: $REASON_NOT_STARTED")
            deleteAll(temporary)
            return Result.Failed(REASON_NOT_STARTED)
        }

        try {
            val reportId = ReportDraftFactory.newReportId()
            val draftScreenshots = withContext(Dispatchers.IO) {
                screenshots.mapIndexed { index, bytes ->
                    val file = Path(SystemTemporaryDirectory, "snapbug-recorder-$reportId.$index.jpg")
                    // Add to the list before writing: a partially written file must be deleted too.
                    temporary += file
                    SystemFileSystem.sink(file).buffered().use { it.write(bytes) }
                    DraftScreenshot(file)
                }
            }
            val thumbnail = if (screenshots.isNotEmpty() && annotations.none { it is Annotation.Blur }) {
                // Thumbnail from the original, without markup. Not from the blurred version either:
                // the list would show what the user covered.
                withContext(Dispatchers.IO) {
                    runCatching { generateThumbnail(screenshots.first(), THUMBNAIL_MAX_SIDE) }
                        .onFailure { logError(TAG, "thumbnail failed", it) }
                        .getOrNull()
                }
            } else {
                null
            }
            val draft = ReportDraftFactory.draft(
                reportId = reportId,
                source = ReportSource.RECORDER_APP,
                config = currentReportsConfig(),
                description = description,
                consentCategories = if (screenshots.isNotEmpty()) listOf(ReportDataCategory.SCREENSHOT.name) else emptyList(),
                screenshots = draftScreenshots,
                annotations = manifestAnnotations(annotations, screenshots.isNotEmpty(), imageWidth, imageHeight),
                video = video,
                audio = audio,
                keyPositionsMs = keyPositionsMs,
                temporaryFiles = temporary.toList(),
                thumbnail = thumbnail,
                reportType = { reportTypeChoice.take() },
                projectId = { reportProjectChoice.take()?.id },
                appOverride = app,
            )
            // A started build isn't cancelled with the source screen: otherwise the package would
            // be half-written and the files orphaned.
            return when (val result = withContext(NonCancellable) { engine.submit(draft) }) {
                // On success the builder already deleted the temp files.
                is BuildResult.Built -> Result.Saved(result.reportId)
                is BuildResult.Failed -> {
                    logError(TAG, "report build failed: ${result.reason}", result.cause)
                    deleteAll(temporary)
                    Result.Failed(result.reason)
                }
            }
        } catch (e: CancellationException) {
            deleteAll(temporary)
            throw e
        } catch (e: Exception) {
            logError(TAG, "report preparation failed", e)
            deleteAll(temporary)
            return Result.Failed(e.message ?: "report preparation failed")
        }
    }

    /**
     * First screenshot markup → manifest annotations. Without a screenshot the annotation would be
     * orphaned (the manifest rejects that), and without the image size it can't be normalized; in
     * both cases the markup is dropped with a log entry and the report doesn't fail.
     */
    private fun manifestAnnotations(
        annotations: List<Annotation>,
        hasScreenshot: Boolean,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ManifestAnnotation> {
        if (annotations.isEmpty()) return emptyList()
        if (!hasScreenshot || imageWidth <= 0 || imageHeight <= 0) {
            logWarning(
                TAG,
                "annotations dropped: hasScreenshot=$hasScreenshot size=${imageWidth}x$imageHeight",
            )
            return emptyList()
        }
        return ReportDraftFactory.annotationsOf(
            annotations = annotations,
            screenshot = 0,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
        )
    }

    private suspend fun deleteAll(paths: List<Path>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.IO + NonCancellable) {
            paths.forEach { path -> runCatching { SystemFileSystem.delete(path, mustExist = false) } }
        }
    }
}
