@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.renderAnnotations
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.consent.IosConsent
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.overlay.isConnectedToDesktop
import io.snapbug.sdk.debugfeedback.runoptions.RunOptionsUi
import io.snapbug.sdk.debugfeedback.internal.toByteArray
import io.snapbug.sdk.debugfeedback.internal.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.writeToFile
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Shared steps of iOS report sources (annotated screenshot from `OverlayWindow`, video from
 * `VideoReportSheet`) on the "draft → `.snapbug` package" path — the iOS twin of
 * `AndroidReportSubmission`: draft preparation with temp file cleanup, choosing the
 * identifier, rendered copies and thumbnail, calling [ReportsEngine.submit] and the result text.
 *
 * Screenshot consent isn't checked here: [ReportBuilder] applies it. Everything except
 * [messageFor] is called off the main thread: this is where files are read, encoded and written.
 * `UIImage` and `UIGraphicsImageRenderer` are thread-safe and fine in the background.
 */
internal object IosReportSubmission {

    private const val TAG = "IosReportSubmission"

    /** Subdirectory of `NSTemporaryDirectory()` where the SDK puts its screenshots, screen recording and frames. */
    private const val SDK_TEMP_DIR = "snapbug-debug-feedback/"

    private const val JPEG_QUALITY = 0.85

    /** Long side of the thumbnail: the list cell is 56 pt, with headroom for screen density. */
    private const val THUMBNAIL_MAX_SIDE = 256.0

    private const val THUMBNAIL_JPEG_QUALITY = 0.8

    /**
     * Temp files accumulated by the source before the draft is handed to the build.
     * A file is added here BEFORE writing: a partially written file must be deleted too.
     */
    class TemporaryFiles {
        private val paths = mutableListOf<Path>()

        fun add(path: String) {
            paths += Path(path)
        }

        fun toList(): List<Path> = paths.toList()
    }

    /**
     * Result of the rendered copy: [path] is the written copy (`null` means no annotations or
     * rendering/writing failed), [thumbnail] is the thumbnail, if requested.
     */
    private class AnnotatedCopy(val path: String?, val thumbnail: ByteArray?)

    /**
     * Prepares the draft and builds the package in one step that is safe for the host process.
     *
     * [prepare] adds each temp file to the given [TemporaryFiles] as soon as it
     * appears, and must pass `temporaryFiles = temporary.toList()` into the draft.
     *
     * - An exception in [prepare] (the host's `screenNameProvider`, network, decoding) doesn't
     *   escape: the error is logged, accumulated files are deleted, and
     *   [BuildResult.Failed] is returned — the source shows `reportSaveFailed`.
     * - Cancellation (screen closed during preparation) is rethrown, but accumulated files are
     *   deleted too.
     * - Once the draft is handed to [submit], the build owns the files: on success
     *   [ReportBuilder] deletes them, on failure [submit] does.
     */
    suspend fun buildAndSubmit(prepare: suspend (TemporaryFiles) -> ReportDraft): BuildResult {
        val temporary = TemporaryFiles()
        var handedOver = false
        try {
            val draft = prepare(temporary)
            handedOver = true
            return submit(draft)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError(TAG, "report preparation failed", e)
            return BuildResult.Failed(e.message ?: "report preparation failed", e)
        } finally {
            if (!handedOver) deleteAll(temporary.toList())
        }
    }

    /**
     * Report draft with a screenshot from the annotation screen. [image] is the screenshot shown on
     * the annotation screen: annotations are normalized by its pixel size (annotation
     * coordinates are in image pixels, which is how `renderAnnotations` draws them too) and the
     * thumbnail is taken from it if there's no rendered copy. The original file [screenshotPath]
     * is not overwritten: markup is drawn into a separate copy, and both go into the package.
     *
     * Temp files include the `extra` files, the rendered copy and the original screenshot if
     * it lives in the SDK temp directory.
     */
    suspend fun screenshotDraft(
        temporary: TemporaryFiles,
        taskId: String,
        config: DebugFeedbackConfig,
        description: String,
        consentCategories: List<String>,
        screenshotPath: String,
        image: UIImage,
        annotations: List<Annotation>,
        audioPath: String? = null,
        voiceClipPaths: List<String> = emptyList(),
        // Only from screens with the type switch: reportTypeChoice.take().
        reportType: ReportType? = null,
        // Only from screens with the project picker: reportProjectChoice.take()?.id.
        projectId: String? = null,
        // Only from screens with the "More options" block: reportRunChoice.take().
        runOptions: ReportRunOptions = ReportRunOptions(),
    ): ReportDraft {
        audioPath?.let { temporary.add(it) }
        voiceClipPaths.forEach { temporary.add(it) }
        if (isSdkTempFile(screenshotPath)) temporary.add(screenshotPath)
        val reportId = reportIdFor(taskId)
        val extraFiles = IosConsent.collect(reportId, consentCategories)
        extraFiles.forEach { temporary.add(it.localPath) }

        val width = pixelWidth(image)
        val height = pixelHeight(image)
        val target = annotatedCopyTarget(reportId, 0)
        temporary.add(target)
        val sourceBytes = if (annotations.isEmpty()) null else readBytes(screenshotPath)
        val annotated = writeAnnotatedCopy(image, sourceBytes, annotations, target, withThumbnail = true)
        val manifestAnnotations: List<ManifestAnnotation> = ReportDraftFactory.annotationsOf(
            annotations = annotations,
            screenshot = 0,
            imageWidth = width,
            imageHeight = height,
        )
        return ReportDraftFactory.draft(
            reportId = reportId,
            source = ReportSource.IOS_SDK,
            config = config,
            description = description,
            consentCategories = consentCategories,
            screenshots = listOf(
                DraftScreenshot(original = Path(screenshotPath), annotated = annotated.path?.let { Path(it) }),
            ),
            annotations = manifestAnnotations,
            audio = audioPath?.let { Path(it) },
            voiceClips = voiceClipPaths.map { Path(it) },
            extraFiles = extraFiles,
            temporaryFiles = temporary.toList(),
            thumbnail = annotated.thumbnail,
            reportType = { reportType },
            projectId = { projectId },
            runOptions = { runOptions },
        )
    }

    /**
     * Voice note draft from the bubble menu: audio plus a snapshot of the screen it was
     * started on, without annotations. The snapshot may be missing (not taken, unreadable) — the
     * note still goes out with audio only: the audio is why it was recorded. Twin of Android `voiceNoteDraft`.
     */
    suspend fun voiceNoteDraft(
        temporary: TemporaryFiles,
        taskId: String,
        config: DebugFeedbackConfig,
        consentCategories: List<String>,
        screenshotPath: String?,
        audioPath: String,
    ): ReportDraft {
        val image = screenshotPath?.let { UIImage.imageWithContentsOfFile(it) }
        if (screenshotPath != null && image != null) {
            return screenshotDraft(
                temporary = temporary,
                taskId = taskId,
                config = config,
                description = Strings.voiceNoteDescription,
                consentCategories = consentCategories,
                screenshotPath = screenshotPath,
                image = image,
                annotations = emptyList(),
                audioPath = audioPath,
            )
        }
        temporary.add(audioPath)
        if (screenshotPath != null && isSdkTempFile(screenshotPath)) temporary.add(screenshotPath)
        val reportId = reportIdFor(taskId)
        val extraFiles = IosConsent.collect(reportId, consentCategories)
        extraFiles.forEach { temporary.add(it.localPath) }
        return ReportDraftFactory.draft(
            reportId = reportId,
            source = ReportSource.IOS_SDK,
            config = config,
            description = Strings.voiceNoteDescription,
            consentCategories = consentCategories,
            audio = Path(audioPath),
            extraFiles = extraFiles,
            temporaryFiles = temporary.toList(),
        )
    }

    /**
     * Report identifier: the source's `taskId` if it's valid as a package name
     * ([PackagePaths.isValidReportId]), otherwise a new UUID. Keeping `taskId` links the package
     * to temp files named after it (screenshot, `extra` files).
     */
    fun reportIdFor(taskId: String?): String =
        taskId?.takeIf { PackagePaths.isValidReportId(it) } ?: ReportDraftFactory.newReportId()

    /** Whether [path] is in the SDK temp directory — only such sources are deleted after the build. */
    fun isSdkTempFile(path: String): Boolean = path.startsWith(sdkTempDir())

    /**
     * Builds the package. The build isn't cancelled together with the source screen ([NonCancellable]):
     * a screen closed mid-build must not leave the report half-written. Reports environment not
     * started — [BuildResult.Failed]; nothing is sent via the old path.
     *
     * On failure [ReportDraft.temporaryFiles] are deleted here: [ReportBuilder] leaves them to
     * the caller, and the iOS source can't retry the build — the screen is closing.
     */
    suspend fun submit(draft: ReportDraft): BuildResult {
        val engine = ReportsRuntime.engineState.value
        val result = if (engine == null) {
            val reason = "reports runtime is not started"
            BuildResult.Failed(reason, IllegalStateException(reason))
        } else {
            try {
                withContext(Dispatchers.IO + NonCancellable) { engine.submit(draft) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BuildResult.Failed(e.message ?: "report submit failed", e)
            }
        }
        if (result is BuildResult.Failed) deleteAll(draft.temporaryFiles)
        return result
    }

    /**
     * Result message: built — "saved, sending" or "saved, no connection"
     * (the queue sends it when connected); not built — a localized string, the cause goes to the log,
     * the raw exception text is never shown to the user. A [run] from the "More options" block adds
     * how the report will be fixed and whether it is verified on a device.
     */
    fun messageFor(result: BuildResult, run: ReportRunOptions? = null, verifyOff: Boolean = false): String = when (result) {
        is BuildResult.Built -> {
            val base = if (isConnectedToDesktop()) Strings.issueSavedSending else Strings.issueSavedNotConnected
            if (run == null) base else "$base · ${RunOptionsUi.confirmation(run, verifyOff)}"
        }
        is BuildResult.Failed -> {
            logError(TAG, "report build failed: ${result.reason}", result.cause)
            Strings.reportSaveFailed
        }
    }

    /**
     * Rendered copy: [annotations] are drawn by the same renderer (`renderAnnotations`) as on the
     * old path, over the source bytes [sourceBytes], and written as JPEG to [target]. No
     * file means no annotations or rendering/writing failed: the report goes out without a copy
     * rather than failing.
     *
     * With [withThumbnail] the thumbnail is taken from the rendered copy (markup and blur are visible
     * in the list too), and if there's no copy, from [source].
     */
    private fun writeAnnotatedCopy(
        source: UIImage,
        sourceBytes: ByteArray?,
        annotations: List<Annotation>,
        target: String,
        withThumbnail: Boolean,
    ): AnnotatedCopy {
        val fallback = { AnnotatedCopy(null, if (withThumbnail) thumbnailOf(source) else null) }
        if (annotations.isEmpty() || sourceBytes == null) return fallback()
        return try {
            val rendered = renderAnnotations(sourceBytes, annotations) ?: return fallback()
            val data = rendered.toNSData()
            if (!writeData(data, target)) return fallback()
            val thumbnail = if (withThumbnail) {
                UIImage.imageWithData(data)?.let { thumbnailOf(it) } ?: thumbnailOf(source)
            } else {
                null
            }
            AnnotatedCopy(target, thumbnail)
        } catch (e: Exception) {
            logError(TAG, "annotated copy render failed", e)
            fallback()
        }
    }

    /**
     * Thumbnail for the report list: [source] scaled down to [THUMBNAIL_MAX_SIDE] on the long
     * side, as JPEG. `null` means it failed: the report goes out without a thumbnail and the list
     * shows a placeholder. It goes into the package only with screenshot consent ([ReportBuilder] decides).
     */
    private fun thumbnailOf(source: UIImage): ByteArray? = try {
        val width = source.size.useContents { width } * source.scale
        val height = source.size.useContents { height } * source.scale
        val longSide = max(width, height)
        if (longSide <= 0.0) {
            null
        } else {
            val k = min(1.0, THUMBNAIL_MAX_SIDE / longSide)
            val targetWidth = max(1.0, floor(width * k))
            val targetHeight = max(1.0, floor(height * k))
            val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
            val renderer = UIGraphicsImageRenderer(size = CGSizeMake(targetWidth, targetHeight), format = format)
            val scaled = renderer.imageWithActions { _ ->
                source.drawInRect(CGRectMake(0.0, 0.0, targetWidth, targetHeight))
            }
            UIImageJPEGRepresentation(scaled, THUMBNAIL_JPEG_QUALITY)?.toByteArray()
        }
    } catch (e: Exception) {
        logError(TAG, "thumbnail failed", e)
        null
    }

    private fun pixelWidth(image: UIImage): Int = (image.size.useContents { width } * image.scale).toInt()

    private fun pixelHeight(image: UIImage): Int = (image.size.useContents { height } * image.scale).toInt()

    private fun readBytes(path: String): ByteArray? =
        NSFileManager.defaultManager.contentsAtPath(path)?.toByteArray()

    /** Writes [data] to [target] (the directory is created); on failure the partial file is deleted. */
    private fun writeData(data: NSData, target: String): Boolean {
        val fm = NSFileManager.defaultManager
        fm.createDirectoryAtPath(
            target.substringBeforeLast('/'),
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        val written = data.writeToFile(target, atomically = true)
        if (!written) {
            logError(TAG, "write failed: $target")
            fm.removeItemAtPath(target, error = null)
        }
        return written
    }

    private fun sdkTempDir(): String = NSTemporaryDirectory().let { if (it.endsWith("/")) it else "$it/" } + SDK_TEMP_DIR

    /** File [name] in the SDK temp directory (the directory is created on write). */
    private fun tempFile(name: String): String = sdkTempDir() + name

    /** File for the rendered copy of screenshot [screenshot] of report [reportId]. */
    private fun annotatedCopyTarget(reportId: String, screenshot: Int): String =
        tempFile("$reportId.$screenshot.annotated.jpg")

    private suspend fun deleteAll(paths: List<Path>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.IO + NonCancellable) {
            paths.forEach { path -> runCatching { SystemFileSystem.delete(path, mustExist = false) } }
        }
    }
}
