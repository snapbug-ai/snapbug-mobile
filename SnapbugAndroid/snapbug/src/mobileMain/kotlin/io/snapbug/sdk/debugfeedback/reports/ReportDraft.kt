package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.consent.CollectedFile
import kotlinx.io.files.Path

/** Скриншот с индексом по порядку в [ReportDraft.screenshots]; `annotated` — отрисованная копия. */
internal class DraftScreenshot(val original: Path, val annotated: Path? = null)

/**
 * Всё, что источник знает об отчёте. Согласия ещё не применены — это делает [ReportBuilder].
 * [temporaryFiles] — файлы источника, которые после успешной сборки больше не нужны
 * (временная запись видео, файлы `ReportFileCollector`); при неудаче они остаются.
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
    /** Клипы голоса экрана аннотации; индекс в списке — индекс клипа (`voice/<i>.m4a`). */
    val voiceClips: List<Path> = emptyList(),
    val timelineJson: String? = null,
    val deviceContextJson: String? = null,
    val stacktrace: String? = null,
    val extraFiles: List<CollectedFile> = emptyList(),
    val thumbnail: ByteArray? = null,
    val temporaryFiles: List<Path> = emptyList(),
    /** Галочка «Автопилот» ([AutopilotPreference]) на момент отправки; уходит в манифест. */
    val autopilot: Boolean? = null,
)
