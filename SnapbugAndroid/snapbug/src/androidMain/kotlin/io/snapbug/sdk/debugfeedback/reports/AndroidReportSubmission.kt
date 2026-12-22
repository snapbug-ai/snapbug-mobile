package io.snapbug.sdk.debugfeedback.reports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.drawAnnotations
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.sdk.debugfeedback.consent.ReportFileCollector
import io.snapbug.sdk.debugfeedback.consent.ReportPolicyResolver
import io.snapbug.sdk.debugfeedback.consent.createConsentStore
import io.snapbug.sdk.debugfeedback.consent.reportFileProducers
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.runoptions.RunOptionsUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Temporary files the report source accumulated before handing the draft to the builder.
 * A file is added here BEFORE it is written: a half-written file must be deleted too.
 */
internal class TemporaryFiles {
    private val paths = mutableListOf<Path>()

    fun add(file: File) {
        paths += Path(file.absolutePath)
    }

    fun add(path: Path) {
        paths += path
    }

    fun toList(): List<Path> = paths.toList()
}

/**
 * Shared steps of the Android report sources (bubble, annotation screen, screen recording) on the
 * "draft -> `.snapbug` package" path: preparing the draft with temp-file cleanup, picking the
 * identifier, rendered copies, calling [ReportsEngine.submit] and reporting the outcome.
 *
 * Screenshot consent is not checked here: [ReportBuilder] applies it.
 */
internal object AndroidReportSubmission {

    private const val TAG = "AndroidReportSubmission"

    private const val SDK_TEMP_DIR = "snapbug-debug-feedback"

    private const val JPEG_QUALITY = 85

    /** Long side of the thumbnail: the list cell is 56dp, with headroom for screen density. */
    private const val THUMBNAIL_MAX_SIDE = 256

    private const val THUMBNAIL_JPEG_QUALITY = 80

    /**
     * Result of a rendered copy: [file] is the written copy (`null` when there are no annotations or
     * rendering/writing failed), [thumbnail] is the thumbnail, if one was requested.
     */
    private class AnnotatedCopy(val file: File?, val thumbnail: ByteArray?)

    /**
     * Prepares the draft and builds the package in one step that is safe for the host process.
     *
     * [prepare] puts each temporary file into the given [TemporaryFiles] as soon as it
     * appears, and must pass `temporaryFiles = temporary.toList()` to the draft.
     *
     * - An exception in [prepare] (host `screenNameProvider`, network, decoding, out of
     *   memory for the bitmap) does not escape: the error is logged, accumulated files
     *   are deleted, [BuildResult.Failed] is returned and the source shows `reportSaveFailed`.
     * - Cancellation (screen destroyed during preparation) is rethrown, but accumulated files
     *   are deleted as well.
     * - Once the draft is handed to [submit], the builder owns the files: on success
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
        } catch (e: OutOfMemoryError) {
            logError(TAG, "report preparation ran out of memory", e)
            return BuildResult.Failed("out of memory", IllegalStateException("out of memory", e))
        } finally {
            if (!handedOver) deleteAll(temporary.toList())
        }
    }

    /**
     * Report draft with a screenshot: bubble and annotation screen. [bitmap] is the already decoded
     * screenshot shown on the annotation screen: annotations are normalized against it
     * (the canvas size from the UI is unreliable) and the rendered version is drawn on its copy,
     * without decoding again. [bitmap] itself is not recycled: the screen owns it.
     *
     * Temporary files include audio, `extra` files, the rendered copy and the original screenshot
     * if it lives in the SDK temp directory.
     */
    suspend fun screenshotDraft(
        context: Context,
        temporary: TemporaryFiles,
        taskId: String,
        config: DebugFeedbackConfig,
        description: String,
        consentCategories: List<String>,
        screenshot: File?,
        bitmap: Bitmap,
        annotations: List<Annotation>,
        audio: File?,
        voiceClips: List<File> = emptyList(),
        // Only from screens with the type switch: reportTypeChoice.take().
        reportType: ReportType? = null,
        // Only from screens with the project picker: reportProjectChoice.take()?.id.
        projectId: String? = null,
        // Only from screens with the "More options" block: reportRunChoice.take().
        runOptions: ReportRunOptions = ReportRunOptions(),
    ): ReportDraft {
        audio?.let { temporary.add(it) }
        voiceClips.forEach { temporary.add(it) }
        if (screenshot != null && isSdkTempFile(context, screenshot)) temporary.add(screenshot)
        val reportId = reportIdFor(taskId)
        val extraFiles = ReportFileCollector.collect(
            taskId = reportId,
            consentCategories = consentCategories,
            producers = reportFileProducers(),
        )
        extraFiles.forEach { temporary.add(Path(it.localPath)) }

        val screenshots = mutableListOf<DraftScreenshot>()
        var manifestAnnotations = emptyList<ManifestAnnotation>()
        var thumbnail: ByteArray? = null
        if (screenshot != null) {
            val target = annotatedCopyTarget(context, reportId, 0)
            temporary.add(target)
            val annotated = writeAnnotatedCopy(bitmap, annotations, target, withThumbnail = true)
            thumbnail = annotated.thumbnail
            screenshots += DraftScreenshot(
                original = Path(screenshot.absolutePath),
                annotated = annotated.file?.let { Path(it.absolutePath) },
            )
            manifestAnnotations = ReportDraftFactory.annotationsOf(
                annotations = annotations,
                screenshot = 0,
                imageWidth = bitmap.width,
                imageHeight = bitmap.height,
            )
        }
        return ReportDraftFactory.draft(
            reportId = reportId,
            source = ReportSource.ANDROID_SDK,
            config = config,
            description = description,
            consentCategories = consentCategories,
            screenshots = screenshots,
            annotations = manifestAnnotations,
            audio = audio?.let { Path(it.absolutePath) },
            voiceClips = voiceClips.map { Path(it.absolutePath) },
            extraFiles = extraFiles,
            temporaryFiles = temporary.toList(),
            thumbnail = thumbnail,
            reportType = { reportType },
            projectId = { projectId },
            runOptions = { runOptions },
        )
    }

    /**
     * Voice note draft from the bubble menu: audio plus a snapshot of the screen where it
     * was started, without annotations. The snapshot may be missing (the strategy did not take it,
     * the file does not decode); the note is still sent, audio-only: audio is why it was recorded.
     */
    suspend fun voiceNoteDraft(
        context: Context,
        temporary: TemporaryFiles,
        taskId: String,
        config: DebugFeedbackConfig,
        consentCategories: List<String>,
        screenshot: File?,
        audio: File,
    ): ReportDraft {
        val bitmap = screenshot?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        if (bitmap != null) {
            try {
                return screenshotDraft(
                    context = context,
                    temporary = temporary,
                    taskId = taskId,
                    config = config,
                    description = Strings.voiceNoteDescription,
                    consentCategories = consentCategories,
                    screenshot = screenshot,
                    bitmap = bitmap,
                    annotations = emptyList(),
                    audio = audio,
                )
            } finally {
                bitmap.recycle()
            }
        }
        temporary.add(audio)
        if (screenshot != null && isSdkTempFile(context, screenshot)) temporary.add(screenshot)
        val reportId = reportIdFor(taskId)
        val extraFiles = ReportFileCollector.collect(
            taskId = reportId,
            consentCategories = consentCategories,
            producers = reportFileProducers(),
        )
        extraFiles.forEach { temporary.add(Path(it.localPath)) }
        return ReportDraftFactory.draft(
            reportId = reportId,
            source = ReportSource.ANDROID_SDK,
            config = config,
            description = Strings.voiceNoteDescription,
            consentCategories = consentCategories,
            audio = Path(audio.absolutePath),
            extraFiles = extraFiles,
            temporaryFiles = temporary.toList(),
        )
    }

    /**
     * Report identifier: the source's `taskId` if it is valid as a package name
     * ([PackagePaths.isValidReportId]), otherwise a new UUID. Keeping `taskId` ties the package
     * to the temporary files named after it (screenshot, audio, `extra` files).
     */
    fun reportIdFor(taskId: String?): String =
        taskId?.takeIf { PackagePaths.isValidReportId(it) } ?: ReportDraftFactory.newReportId()

    /**
     * Rendered copy: [annotations] (in pixel coordinates) are drawn on a mutable copy of
     * [source] by the same renderer (`drawAnnotations`) behind `renderAnnotations`, "Ask
     * AI" and the task screen, and written as JPEG to [target]. The copy is recycled right away,
     * [source] is left untouched. No file means no annotations or rendering/writing failed: the report
     * is sent without the copy instead of failing.
     *
     * With [withThumbnail] the thumbnail is taken from the rendered copy (markup and blur show up in
     * the list too), and from [source] if there is no copy.
     */
    private fun writeAnnotatedCopy(
        source: Bitmap,
        annotations: List<Annotation>,
        target: File,
        withThumbnail: Boolean,
    ): AnnotatedCopy {
        val fallback = { AnnotatedCopy(null, if (withThumbnail) thumbnailOf(source) else null) }
        if (annotations.isEmpty()) return fallback()
        val copy = try {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } catch (e: OutOfMemoryError) {
            logError(TAG, "annotated copy: out of memory", e)
            null
        } ?: return fallback()
        return try {
            drawAnnotations(copy, annotations)
            val file = if (writeJpeg(copy, target)) target else null
            AnnotatedCopy(file, if (withThumbnail) thumbnailOf(copy) else null)
        } catch (e: Exception) {
            logError(TAG, "annotated copy render failed", e)
            fallback()
        } finally {
            copy.recycle()
        }
    }

    /**
     * Thumbnail for the report list: [source] scaled down to [THUMBNAIL_MAX_SIDE] on the long
     * side, as JPEG. [source] is left untouched. `null` means it failed: the report is sent without a
     * thumbnail and the list shows a per-type placeholder. It goes into the package only with screenshot
     * consent (decided by [ReportBuilder]).
     */
    private fun thumbnailOf(source: Bitmap): ByteArray? {
        val longSide = maxOf(source.width, source.height)
        if (longSide <= 0) return null
        val scale = minOf(1f, THUMBNAIL_MAX_SIDE.toFloat() / longSide)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return try {
            val scaled = Bitmap.createScaledBitmap(source, width, height, true)
            try {
                val out = ByteArrayOutputStream()
                if (scaled.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_JPEG_QUALITY, out)) out.toByteArray() else null
            } finally {
                if (scaled !== source) scaled.recycle()
            }
        } catch (e: Exception) {
            logError(TAG, "thumbnail failed", e)
            null
        } catch (e: OutOfMemoryError) {
            logError(TAG, "thumbnail: out of memory", e)
            null
        }
    }

    /** JPEG from [bitmap] into [target]; on failure the half-written file is deleted. */
    private fun writeJpeg(bitmap: Bitmap, target: File): Boolean {
        val written = try {
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        } catch (e: Exception) {
            logError(TAG, "jpeg write failed: ${target.absolutePath}", e)
            false
        }
        if (!written) runCatching { target.delete() }
        return written
    }

    /** File [name] in the SDK temp directory (the directory is created on write). */
    fun tempFile(context: Context, name: String): File = File(File(context.cacheDir, SDK_TEMP_DIR), name)

    private fun annotatedCopyTarget(context: Context, reportId: String, screenshot: Int): File =
        tempFile(context, "$reportId.$screenshot.annotated.jpg")

    /**
     * Whether [file] is in the SDK temp directory. Only such original screenshots are deleted
     * after the build: the host app can supply the snapshot strategy, and its file is not ours.
     */
    fun isSdkTempFile(context: Context, file: File): Boolean {
        val dir = File(context.cacheDir, SDK_TEMP_DIR)
        return runCatching { file.canonicalFile.startsWith(dir.canonicalFile) }.getOrDefault(false)
    }

    /**
     * Consents for a source without a consent dialog (screen recording): the central policy plus
     * the saved local choice, the same set the bubble dialog opens with, and the same as
     * iOS `IosConsent.resolveCategories`. `extra` files and the thread dump are collected the same
     * way as for other sources.
     */
    fun storedConsentCategories(): List<String> {
        val seed = ReportPolicyResolver.resolveSeed(createConsentStore())
        return ConsentSelectionMapper.fromChecks(ConsentSelectionMapper.toChecks(seed)).consentCategories
    }

    /**
     * Builds the package. The build is not cancelled together with the source screen ([NonCancellable]):
     * a screen closed mid-write must not leave the report half-written. If the SDK is off
     * ([ReportsRuntime.isStarted] = `false`), returns [BuildResult.Failed] and nothing is sent.
     *
     * On failure [ReportDraft.temporaryFiles] are deleted here: [ReportBuilder] leaves them to the
     * caller, and an Android source cannot retry the build since the screen closes. Without this,
     * screen recordings and frames would pile up in `cacheDir`.
     */
    suspend fun submit(draft: ReportDraft): BuildResult {
        val result = if (!ReportsRuntime.isStarted) {
            val reason = "reports runtime is not started"
            BuildResult.Failed(reason, IllegalStateException(reason))
        } else {
            try {
                withContext(Dispatchers.IO + NonCancellable) { ReportsRuntime.engine.submit(draft) }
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
     * Outcome message: built means "saved, sending" or "saved, no connection"
     * (the queue sends it on connect); not built means a localized string, the cause goes to the log,
     * the raw exception text is never shown to the user. A [run] from the "More options" block adds
     * how the report will be fixed and whether it is verified on a device.
     */
    fun messageFor(result: BuildResult, run: ReportRunOptions? = null, verifyOff: Boolean = false): String = when (result) {
        is BuildResult.Built -> {
            val base = if (isConnected()) Strings.issueSavedSending else Strings.issueSavedNotConnected
            if (run == null) base else "$base · ${RunOptionsUi.confirmation(run, verifyOff)}"
        }
        is BuildResult.Failed -> {
            logError(TAG, "report build failed: ${result.reason}", result.cause)
            Strings.reportSaveFailed
        }
    }

    /**
     * Shows [messageFor] on the main thread via the application context: the screen may already
     * be closed and its scope cancelled. The outcome of an already built report is reported anyway.
     */
    suspend fun showResult(context: Context, result: BuildResult, run: ReportRunOptions? = null, verifyOff: Boolean = false) {
        val message = messageFor(result, run, verifyOff)
        val appContext = context.applicationContext
        withContext(Dispatchers.Main + NonCancellable) {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun deleteAll(paths: List<Path>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.IO + NonCancellable) {
            paths.forEach { path -> runCatching { File(path.toString()).delete() } }
        }
    }

    private fun isConnected(): Boolean =
        Snapbug.instance?.connectionState?.value is SnapbugConnectionState.Connected
}
