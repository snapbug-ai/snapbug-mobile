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
 * Общая часть черновика отчёта для всех источников (пузырь, аннотация, запись экрана, iOS):
 * идентификатор, время, приложение, экран, таймлайн, контекст устройства и дамп потоков.
 * Источник добавляет только то, что знает он сам: описание, согласия, скриншоты, медиа.
 */
internal object ReportDraftFactory {

    private const val TAG = "ReportDraftFactory"

    /** UUID в каноническом виде (36 символов `[0-9a-f-]`): проходит `PackagePaths.isValidReportId`. */
    @OptIn(ExperimentalUuidApi::class)
    fun newReportId(): String = Uuid.random().toString()

    /**
     * Аннотации в пиксельных координатах скриншота → аннотации манифеста с геометрией в долях
     * размера картинки. Нормализуется по размеру самого изображения, а не холста, на котором
     * рисовали. Тип и цвет — те же, что уходили на десктоп по старому пути (`StartTask`). Идентификатор
     * `ann_<скриншот>_<порядковый номер>` уникален в пределах отчёта: по старому пути было
     * `ann_<номер>`, и у аннотаций разных скриншотов id совпадали.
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
     * Обратный перевод к [annotationsOf]: аннотации манифеста кадра [screenshot] → аннотации в
     * пиксельных координатах картинки [imageWidth]×[imageHeight] — для дорисовки на экране отчёта,
     * когда в пакете есть только оригинал скриншота. Картинка может быть уменьшена при
     * декодировании: нормализованная геометрия масштабируется по её фактическому размеру.
     *
     * Пропускаются аннотации других кадров, без геометрии и неизвестного типа. Геометрия с
     * `normalized = false` уже в пикселях и не масштабируется. Цвет не в виде `#RRGGBB`
     * (решётка необязательна) отбрасывается и рисуется цветом по умолчанию: разбор такого
     * цвета бросил бы исключение.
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
     * Черновик с заполненной общей частью. Согласия здесь применяются только к дампу потоков:
     * без CRASH он даже не снимается. Остальное (скриншоты, файлы `extra/`) режет [ReportBuilder].
     * Вспомогательные части (таймлайн, контекст устройства, дамп, экран) не должны сорвать
     * отчёт: их сбой даёт пустое поле и запись в лог.
     *
     * [threadDump] — шов для тестов: на хосте настоящий дамп бывает пустым, и проверка «дамп
     * приложен» ничего бы не проверяла. Без CRASH он не вызывается вовсе.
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
    ): ReportDraft = ReportDraft(
        reportId = reportId,
        createdAtMs = Clock.System.now().toEpochMilliseconds(),
        source = source,
        app = resolveAppInfo(currentAppInfo(), config.appVersion),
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
        // Галочка есть только у экрана SDK; у рекордера своего «Починить» с телефона нет.
        autopilot = autopilot().takeIf { source == ReportSource.ANDROID_SDK || source == ReportSource.IOS_SDK },
    )

    /**
     * `appVersion` из конфигурации, если задан, перекрывает `versionName` платформы.
     * Без данных платформы `null` даже при заданном `appVersion`: у [AppInfo] обязателен
     * идентификатор приложения, а выдумывать его нельзя.
     */
    fun resolveAppInfo(platform: AppInfo?, appVersion: String?): AppInfo? {
        if (platform == null) return null
        return if (appVersion != null) platform.copy(versionName = appVersion) else platform
    }
}
