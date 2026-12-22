package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.AnnotationDataType
import io.snapbug.annotation.NormalizedGeometry
import io.snapbug.annotation.toAnnotation
import io.snapbug.annotation.toAnnotationData
import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ManifestGeometry
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.consent.CollectedFile
import io.snapbug.sdk.debugfeedback.consent.CrashConsentPolicy
import io.snapbug.sdk.debugfeedback.internal.buildDeviceContext
import io.snapbug.sdk.debugfeedback.internal.captureThreadDump
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.recorder.TimelineSnapshotJson
import kotlinx.io.files.Path
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The shared part of a report draft for all sources (bubble, annotation, screen recording, iOS):
 * id, time, app, screen, timeline, device context and thread dump. The source adds only what it
 * knows itself: description, consents, screenshots, media.
 */
internal object ReportDraftFactory {

    private const val TAG = "ReportDraftFactory"

    /** Canonical UUID (36 chars of `[0-9a-f-]`): passes `PackagePaths.isValidReportId`. */
    @OptIn(ExperimentalUuidApi::class)
    fun newReportId(): String = Uuid.random().toString()

    /**
     * Annotations in screenshot pixel coordinates → manifest annotations with geometry as fractions
     * of the image size. Normalized by the image's own size, not the canvas it was drawn on. The id
     * `ann_<screenshot>_<sequence>` is unique within the report, so annotations of different
     * screenshots never share an id.
     */
    fun annotationsOf(
        annotations: List<Annotation>,
        screenshot: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ManifestAnnotation> = annotations.mapIndexed { index, annotation ->
        val data = annotation.toAnnotationData(
            imageWidth = imageWidth.toFloat(),
            imageHeight = imageHeight.toFloat(),
            id = "ann_${screenshot}_$index",
        )
        ManifestAnnotation(
            screenshot = screenshot,
            type = data.type.name.lowercase(),
            id = data.id,
            label = data.label,
            text = data.text,
            color = data.color,
            geometry = ManifestGeometry(
                normalized = true,
                fromX = data.geometry.fromX,
                fromY = data.geometry.fromY,
                toX = data.geometry.toX,
                toY = data.geometry.toY,
            ),
            voiceClip = annotation.voiceClip,
        )
    }

    /**
     * Inverse of [annotationsOf]: manifest annotations of frame [screenshot] → annotations in pixel
     * coordinates of an [imageWidth]×[imageHeight] image, for drawing on the report screen when the
     * package has only the original screenshot. The image may be downscaled on decode, so normalized
     * geometry is scaled by its actual size.
     *
     * Annotations of other frames, without geometry or of unknown type are skipped. Geometry with
     * `normalized = false` is already in pixels and isn't scaled. A color not in `#RRGGBB` form (the
     * hash is optional) is dropped and the default color is used: parsing it would throw.
     */
    fun pixelAnnotationsOf(
        annotations: List<ManifestAnnotation>,
        screenshot: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): List<Annotation> = annotations
        .filter { it.screenshot == screenshot }
        .mapNotNull { manifest ->
            val geometry = manifest.geometry ?: return@mapNotNull null
            val type = AnnotationDataType.entries.firstOrNull { it.name.equals(manifest.type, ignoreCase = true) }
                ?: return@mapNotNull null
            val data = AnnotationData(
                id = manifest.id.orEmpty(),
                type = type,
                color = manifest.color?.takeIf { HEX_COLOR.matches(it) },
                geometry = NormalizedGeometry(geometry.fromX, geometry.fromY, geometry.toX, geometry.toY),
                label = manifest.label,
                text = manifest.text,
            )
            if (geometry.normalized) {
                data.toAnnotation(imageWidth.toFloat(), imageHeight.toFloat())
            } else {
                data.toAnnotation(1f, 1f)
            }
        }

    private val HEX_COLOR = Regex("#?[0-9A-Fa-f]{6}")

    /**
     * A draft with the shared part filled in. Consents are applied here only to the thread dump:
     * without CRASH it isn't even taken. Everything else (screenshots, `extra/` files) is cut by
     * [ReportBuilder]. Auxiliary parts (timeline, device context, dump, screen) must not break the
     * report: a failure leaves the field empty and logs it.
     *
     * [threadDump] is a test seam: on the host a real dump can be empty, so "dump attached" would
     * check nothing. Without CRASH it isn't called at all.
     */
    suspend fun draft(
        reportId: String,
        source: ReportSource,
        config: DebugFeedbackConfig,
        description: String,
        consentCategories: List<String>,
        screenshots: List<DraftScreenshot> = emptyList(),
        annotations: List<ManifestAnnotation> = emptyList(),
        video: Path? = null,
        audio: Path? = null,
        voiceClips: List<Path> = emptyList(),
        keyPositionsMs: List<Long> = emptyList(),
        extraFiles: List<CollectedFile> = emptyList(),
        temporaryFiles: List<Path> = emptyList(),
        thumbnail: ByteArray? = null,
        threadDump: () -> String = ::captureThreadDump,
        autopilot: () -> Boolean = { reportAutopilot.isEnabled() },
        // Only screens with the type switch pass it (ReportTypeChoice.take); everything else is "Auto".
        reportType: () -> ReportType? = { null },
        // Only screens with the project picker pass it (ReportProjectChoice.take); everything else lets the desktop decide.
        projectId: () -> String? = { null },
        // Only screens with the "More options" block pass it (ReportRunChoice.take); everything else uses defaults.
        runOptions: () -> ReportRunOptions = { ReportRunOptions() },
        // The app the report is about when it is not this one (the recorder captures other apps).
        appOverride: AppInfo? = null,
    ): ReportDraft {
        // The "More options" block exists only on the SDK screens; the recorder gets it later.
        val type = reportType().takeIf {
            source == ReportSource.ANDROID_SDK || source == ReportSource.IOS_SDK || source == ReportSource.RECORDER_APP
        }
        // An idea has no fix run to tune: a stale choice never rides on it, even if the screen
        // missed the type change. The choice is still taken, so it cannot leak into the next report.
        val sdkScreen = source == ReportSource.ANDROID_SDK || source == ReportSource.IOS_SDK
        val run = (if (sdkScreen) runOptions() else ReportRunOptions())
            .takeIf { type != ReportType.IDEA } ?: ReportRunOptions()
        return ReportDraft(
            reportId = reportId,
            createdAtMs = Clock.System.now().toEpochMilliseconds(),
            source = source,
            app = appOverride ?: resolveAppInfo(currentAppInfo(), config.appVersion),
            screen = config.screenNameProvider?.let { provider ->
                runCatching { provider() }.onFailure { logError(TAG, "screenNameProvider failed", it) }.getOrNull()
            },
            description = description,
            screenshots = screenshots,
            annotations = annotations,
            keyPositionsMs = keyPositionsMs,
            consentCategories = consentCategories,
            video = video,
            audio = audio,
            voiceClips = voiceClips,
            timelineJson = runCatching { TimelineSnapshotJson.build(reportId) }
                .onFailure { logError(TAG, "timeline snapshot failed", it) }
                .getOrNull(),
            deviceContextJson = runCatching { buildDeviceContext().toString() }
                .onFailure { logError(TAG, "device context failed", it) }
                .getOrNull(),
            stacktrace = if (CrashConsentPolicy.isCrashConsented(consentCategories)) {
                runCatching { threadDump() }
                    .onFailure { logError(TAG, "thread dump failed", it) }
                    .getOrNull()?.ifBlank { null }
            } else {
                null
            },
            extraFiles = extraFiles,
            thumbnail = thumbnail,
            temporaryFiles = temporaryFiles,
            // Only the SDK screen has the checkbox; the recorder has no "Fix" from the phone.
            autopilot = autopilot().takeIf { source == ReportSource.ANDROID_SDK || source == ReportSource.IOS_SDK },
            reportType = type,
            projectId = projectId().takeIf { !it.isNullOrBlank() },
            runMode = run.runMode,
            verify = run.verify,
        )
    }

    /**
     * `appVersion` from the config, if set, overrides the platform `versionName`. Without platform
     * data the result is `null` even with `appVersion` set: [AppInfo] requires an app identifier,
     * and we can't make one up.
     */
    fun resolveAppInfo(platform: AppInfo?, appVersion: String?): AppInfo? {
        if (platform == null) return null
        return if (appVersion != null) platform.copy(versionName = appVersion) else platform
    }
}
