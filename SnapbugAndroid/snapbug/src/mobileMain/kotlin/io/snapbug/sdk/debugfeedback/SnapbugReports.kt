package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.internal.logWarning
import io.snapbug.sdk.debugfeedback.platform.generateThumbnail
import io.snapbug.sdk.debugfeedback.reports.BuildResult
import io.snapbug.sdk.debugfeedback.reports.DraftScreenshot
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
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
 * Публичный вход для приложений-обёрток (RecorderApp): отчёт собирается в пакет `.snapbug`,
 * ложится в хранилище SDK и уходит очередью SDK, когда есть подключение. Подключение для
 * сохранения не нужно.
 *
 * Работает только после запуска SDK (Android — `SnapbugDebugFeedbackSdk.init` или
 * `updateConfig` с `enabled = true`); до этого [submit] возвращает [Result.Failed].
 */
object SnapbugReports {

    private const val TAG = "SnapbugReports"

    /** Причина [Result.Failed], когда хранилище и очередь пакетов не запущены. */
    internal const val REASON_NOT_STARTED = "sdk not started"

    /** Длинная сторона миниатюры для списка отчётов (как у Android-источников). */
    private const val THUMBNAIL_MAX_SIDE = 256

    /**
     * Итог [submit]. [Failed.reason] — для лога и диагностики, не для пользователя: показывать
     * его как есть нельзя, это сырой текст исключения.
     */
    sealed interface Result {
        /** Пакет собран и лежит в хранилище; отправит очередь (сразу или при подключении). */
        data class Saved(val reportId: String) : Result

        /** Пакет не собран. */
        data class Failed(val reason: String) : Result
    }

    /**
     * Собирает отчёт в пакет и ставит его в очередь отправки.
     *
     * [annotations] — разметка первого скриншота в пиксельных координатах картинки
     * [imageWidth]×[imageHeight]; без скриншотов или без размера картинки она отбрасывается.
     * Файлы [videoPath]/[audioPath] SDK удаляет после сборки — при любом итоге, в том числе
     * [Result.Failed]. Скриншоты SDK сам пишет во временные файлы и сам же их удаляет.
     *
     * Своего выбора согласий у приложения-обёртки нет: в пакет идёт только то, что пользователь
     * явно отдал (скриншоты с разметкой, видео, звук, описание). Переданные скриншоты считаются
     * явным согласием `SCREENSHOT` — без него `ReportBuilder` выбросил бы их и разметку; CRASH не
     * ставится, поэтому файлы `extra` и дамп потоков не собираются. Контекст устройства и таймлайн — как у остальных источников.
     *
     * Исключения наружу не выходят (итог — [Result.Failed]); отмена пробрасывается, временные
     * файлы при этом тоже удаляются. Сама сборка, начавшись, отменой не прерывается.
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
    ): Result {
        // Файлы вызывающего — на нашей ответственности с первой строки: по контракту они
        // удаляются при любом итоге.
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
                    // В список — до записи: недописанный файл тоже должен быть удалён.
                    temporary += file
                    SystemFileSystem.sink(file).buffered().use { it.write(bytes) }
                    DraftScreenshot(file)
                }
            }
            val thumbnail = if (screenshots.isNotEmpty() && annotations.none { it is Annotation.Blur }) {
                // Миниатюра — с оригинала, без разметки. С размытием её не делаем: в списке
                // было бы видно то, что пользователь закрыл.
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
            )
            // Начатая сборка не отменяется вместе с экраном-источником: иначе пакет остался бы
            // недописанным, а файлы — ничьими.
            return when (val result = withContext(NonCancellable) { engine.submit(draft) }) {
                // При успехе временные файлы удалил сборщик.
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
     * Разметка первого скриншота → аннотации манифеста. Без скриншота аннотация осиротела бы
     * (манифест такую отклоняет), без размера картинки её не нормализовать — в обоих случаях
     * разметка отбрасывается с записью в лог, отчёт не проваливается.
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
