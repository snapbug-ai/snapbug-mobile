package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackageLimits
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.WrittenPackage
import io.snapbug.sdk.debugfeedback.consent.ScreenshotRetentionPolicy
import io.snapbug.sdk.plugins.debugfeedback.DebugFeedbackFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal sealed interface BuildResult {
    class Built(val reportId: String) : BuildResult
    /** The report wasn't created; [reason] is for the user message; no temp package is left on disk. */
    class Failed(val reason: String, val cause: Throwable) : BuildResult
}

/**
 * Builds a package from a draft once: applies consents, writes `<reportId>.snapbug` to the store
 * and registers it as `pending`. It doesn't send anything; the queue does.
 *
 * [pairingRoom]: the desktop the SDK is paired with now; recorded with a package that names a
 * project ([io.snapbug.reportcore.ReportState.projectRoom]).
 */
internal class ReportBuilder(
    private val store: ReportStore,
    private val fs: FileSystem = SystemFileSystem,
    private val limits: PackageLimits = PackageLimits(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val pairingRoom: () -> String? = { null },
) {
    private val writer = ReportPackageWriter(fs, limits)

    suspend fun build(draft: ReportDraft): BuildResult = withContext(io) {
        var written: WrittenPackage? = null
        try {
            // packagePath() inside try: an invalid reportId (require() throws
            // IllegalArgumentException) must return Failed, not make build() throw.
            val target = store.packagePath(draft.reportId)
            // Packages are immutable: a repeated reportId must not overwrite an already built file.
            // Check the file itself, not state, so an orphan (package without a state.json entry) is protected too.
            if (fs.exists(target)) {
                val reason = "report ${draft.reportId} already exists"
                return@withContext BuildResult.Failed(reason, IllegalStateException(reason))
            }
            written = writer.write(manifestOf(draft), entriesOf(draft), target)
            store.add(written, projectRoom = draft.projectId?.let { pairingRoom() })
            draft.temporaryFiles.forEach { runCatching { fs.delete(it, mustExist = false) } }
            BuildResult.Built(draft.reportId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The package may have been fully written before the failure (e.g. ReportStore.add on a
            // closed store); don't leave it on disk without a state.json entry.
            if (written != null) runCatching { fs.delete(written.path, mustExist = false) }
            BuildResult.Failed(e.message ?: e::class.simpleName ?: "build failed", e)
        }
    }

    private fun manifestOf(draft: ReportDraft) = ReportManifest(
        reportId = draft.reportId,
        createdAtMs = draft.createdAtMs,
        source = draft.source,
        app = draft.app,
        screen = draft.screen,
        description = draft.description,
        // Annotations reference screenshots/N.jpg by index: without screenshot consent the file
        // isn't packaged, and ManifestJson.validate() rejects an orphaned annotation, so
        // annotations fall under the same consent.
        annotations = if (ScreenshotRetentionPolicy.isScreenshotConsented(draft.consentCategories)) {
            // A reader would reject a reference to a clip missing from the package: we lose that
            // mark's voice, not the whole report.
            draft.annotations.map { a ->
                a.voiceClip?.takeIf { it !in draft.voiceClips.indices }?.let { a.copy(voiceClip = null) } ?: a
            }
        } else {
            emptyList()
        },
        keyPositionsMs = draft.keyPositionsMs,
        consentCategories = draft.consentCategories,
        autopilot = draft.autopilot,
        reportType = draft.reportType?.wire,
        projectId = draft.projectId,
        runMode = draft.runMode?.wire,
        verify = draft.verify?.wire,
    )

    private fun entriesOf(draft: ReportDraft): List<PackageEntry> = buildList {
        val consent = draft.consentCategories.toSet()
        // Screenshots, their annotated copies and the thumbnail only with explicit SCREENSHOT consent.
        if (ScreenshotRetentionPolicy.isScreenshotConsented(draft.consentCategories)) {
            // The thumbnail is cosmetic: an oversized one is dropped, the report doesn't fail.
            draft.thumbnail?.takeIf { it.size <= limits.maxThumbnailBytes }?.let {
                add(PackageEntry.FromBytes(PackagePaths.THUMBNAIL, it))
            }
            draft.screenshots.forEachIndexed { i, shot ->
                add(PackageEntry.FromFile(PackagePaths.screenshot(i), shot.original))
                shot.annotated?.let { add(PackageEntry.FromFile(PackagePaths.annotatedScreenshot(i), it)) }
            }
        }
        // Video and audio aren't gated by SCREENSHOT: the user starts recording them with a separate
        // explicit action, they're not a side-effect screen capture.
        draft.video?.let { add(PackageEntry.FromFile(PackagePaths.VIDEO, it)) }
        draft.audio?.let { add(PackageEntry.FromFile(PackagePaths.AUDIO, it)) }
        // Voice clips are like audio: recorded by an explicit action, not gated by SCREENSHOT.
        draft.voiceClips.forEachIndexed { i, clip -> add(PackageEntry.FromFile(PackagePaths.voiceClip(i), clip)) }
        draft.timelineJson?.let { add(PackageEntry.FromBytes(PackagePaths.TIMELINE, it.encodeToByteArray())) }
        draft.deviceContextJson?.let { add(PackageEntry.FromBytes(PackagePaths.DEVICE_CONTEXT, it.encodeToByteArray())) }
        if (ReportDataCategory.CRASH.name in consent) {
            draft.stacktrace?.let { add(PackageEntry.FromBytes(PackagePaths.STACKTRACE, it.encodeToByteArray())) }
        }
        for (file in draft.extraFiles) {
            val (category, path) = EXTRA_FILES[file.remotePath] ?: continue
            if (category.name !in consent) continue
            val localPath = Path(file.localPath)
            // A producer may return a path to a file that's already gone: skip it, like an oversized
            // thumbnail; the report doesn't fail because of it.
            if (fs.exists(localPath)) add(PackageEntry.FromFile(path, localPath))
        }
    }

    private companion object {
        /** Name under which `ReportFileProducers` return a file → consent and path in the package. */
        val EXTRA_FILES = mapOf(
            DebugFeedbackFiles.ANALYTICS to (ReportDataCategory.ANALYTICS to PackagePaths.EXTRA_ANALYTICS),
            DebugFeedbackFiles.LOGS to (ReportDataCategory.LOGS to PackagePaths.EXTRA_LOGS),
            DebugFeedbackFiles.NETWORK to (ReportDataCategory.NETWORK_BODIES to PackagePaths.EXTRA_NETWORK),
            DebugFeedbackFiles.PREFS to (ReportDataCategory.SHARED_PREFS to PackagePaths.EXTRA_PREFS),
        )
    }
}
