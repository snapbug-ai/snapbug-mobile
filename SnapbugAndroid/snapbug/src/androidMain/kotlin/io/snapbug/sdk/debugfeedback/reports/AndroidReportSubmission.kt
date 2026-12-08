package io.snapbug.sdk.debugfeedback.reports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.drawAnnotations
import io.snapbug.annotation.toAnnotation
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Временные файлы, накопленные источником отчёта до передачи черновика в сборку.
 * Файл добавляется сюда ДО записи: недописанный файл тоже должен быть удалён.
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
 * Подготовленный кадр видео-ревью: скриншот черновика и его аннотации в пикселях кадра.
 * [thumbnail] — миниатюра для списка отчётов, только у кадра с индексом 0.
 */
internal class PreparedFrame(
    val screenshot: DraftScreenshot,
    val annotations: List<Annotation>,
    val width: Int,
    val height: Int,
    val thumbnail: ByteArray? = null,
)

/**
 * Общие шаги Android-источников отчёта (пузырь, экран аннотаций, запись экрана) на пути
 * «черновик → пакет `.snapbug`»: подготовка черновика с уборкой временных файлов, выбор
 * идентификатора, отрисованные копии, вызов [ReportsEngine.submit] и сообщение об итоге.
 *
 * Согласие на скриншоты здесь не проверяется: его применяет [ReportBuilder].
 */
internal object AndroidReportSubmission {

    private const val TAG = "AndroidReportSubmission"

    /** Каталог в `cacheDir`, куда SDK кладёт свои временные скриншоты, звук и файлы `extra`. */
    private const val SDK_TEMP_DIR = "snapbug-debug-feedback"

    private const val JPEG_QUALITY = 85

    /** Длинная сторона миниатюры: ячейка списка 56dp, с запасом на плотность экрана. */
    private const val THUMBNAIL_MAX_SIDE = 256

    private const val THUMBNAIL_JPEG_QUALITY = 80

    /**
     * Итог отрисованной копии: [file] — записанная копия (`null` — аннотаций нет или отрисовка/запись
     * не удалась), [thumbnail] — миниатюра, если её просили.
     */
    private class AnnotatedCopy(val file: File?, val thumbnail: ByteArray?)

    /**
     * Подготовка черновика и сборка пакета одним шагом, безопасным для процесса хоста.
     *
     * [prepare] складывает каждый временный файл в переданный [TemporaryFiles] сразу, как тот
     * появился, и обязан передать в черновик `temporaryFiles = temporary.toList()`.
     *
     * - Исключение в [prepare] (хостовый `screenNameProvider`, сеть, декодирование, нехватка
     *   памяти на bitmap) не вылетает наружу: ошибка уходит в лог, накопленные файлы
     *   удаляются, возвращается [BuildResult.Failed] — источник показывает `reportSaveFailed`.
     * - Отмена (экран уничтожен во время подготовки) пробрасывается, но накопленные файлы
     *   тоже удаляются.
     * - После передачи черновика в [submit] файлами владеет сборка: при успехе их удаляет
     *   [ReportBuilder], при неудаче — [submit].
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
     * Черновик отчёта со скриншотом — пузырь и экран аннотаций. [bitmap] — уже декодированный
     * скриншот, который показывался на экране аннотаций: по нему нормализуются аннотации
     * (размер холста из UI ненадёжен) и с его копии рисуется отрисованная версия, без
     * повторного декодирования. Сам [bitmap] не освобождается — им владеет экран.
     *
     * Во временные файлы попадают звук, файлы `extra`, отрисованная копия и исходный скриншот,
     * если он лежит во временном каталоге SDK.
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
        )
    }

    /**
     * Черновик голосовой заметки из меню пузыря: звук плюс снимок экрана, на котором её
     * начали, без аннотаций. Снимка может не быть (стратегия не сняла, файл не декодируется) —
     * заметка всё равно уходит, только звуком: ради звука её и записывали.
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
     * Кадр видео-ревью декодируется один раз:из одного bitmap берутся размер, JPEG без разметки
     * (`<reportId>.<index>.jpg`; в пакете кадры лежат как `screenshots/N.jpg`, а с десктопа
     * приходят PNG) и отрисованная копия. Bitmap освобождается в любом исходе. `null` — кадр
     * не декодируется или не записывается; источник его пропускает.
     */
    fun prepareFrame(
        context: Context,
        temporary: TemporaryFiles,
        reportId: String,
        index: Int,
        frameBytes: ByteArray,
        annotations: List<AnnotationData>,
    ): PreparedFrame? {
        val bitmap = BitmapFactory.decodeByteArray(frameBytes, 0, frameBytes.size) ?: return null
        try {
            val width = bitmap.width
            val height = bitmap.height
            val original = tempFile(context, "$reportId.$index.jpg")
            temporary.add(original)
            if (!writeJpeg(bitmap, original)) return null
            val pixelAnnotations = annotations.map { it.toAnnotation(width.toFloat(), height.toFloat()) }
            val target = annotatedCopyTarget(context, reportId, index)
            temporary.add(target)
            val annotated = writeAnnotatedCopy(bitmap, pixelAnnotations, target, withThumbnail = index == 0)
            return PreparedFrame(
                screenshot = DraftScreenshot(
                    original = Path(original.absolutePath),
                    annotated = annotated.file?.let { Path(it.absolutePath) },
                ),
                annotations = pixelAnnotations,
                width = width,
                height = height,
                thumbnail = annotated.thumbnail,
            )
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Идентификатор отчёта: `taskId` источника, если он годится в имя пакета
     * ([PackagePaths.isValidReportId]), иначе новый UUID. Сохранение `taskId` связывает пакет
     * с временными файлами, названными по нему (скриншот, звук, файлы `extra`).
     */
    fun reportIdFor(taskId: String?): String =
        taskId?.takeIf { PackagePaths.isValidReportId(it) } ?: ReportDraftFactory.newReportId()

    /**
     * Отрисованная копия: [annotations] (в пиксельных координатах) рисуются на изменяемой копии
     * [source] тем же рендерером (`drawAnnotations`), что стоит за `renderAnnotations`, «Спросить
     * AI» и экраном задачи, и пишутся JPEG-ом в [target]. Копия освобождается сразу, [source]
     * не трогается. Файла нет — аннотаций нет или отрисовка/запись не удалась: отчёт уходит без
     * копии, а не проваливается.
     *
     * При [withThumbnail] миниатюра снимается с отрисованной копии (разметка и размытие видны и
     * в списке), а если копии нет — с [source].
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
     * Миниатюра для списка отчётов: [source], уменьшенный до [THUMBNAIL_MAX_SIDE] по длинной
     * стороне, в JPEG. [source] не трогается. `null` — не удалось: отчёт уходит без миниатюры,
     * а список показывает заглушку по типу. В пакет она попадает только с согласием на скриншоты
     * (это решает [ReportBuilder]).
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

    /** JPEG из [bitmap] в [target]; при неудаче недописанный файл удаляется. */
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

    /** Файл [name] во временном каталоге SDK (каталог создаётся при записи). */
    fun tempFile(context: Context, name: String): File = File(File(context.cacheDir, SDK_TEMP_DIR), name)

    /** Файл для отрисованной копии скриншота [screenshot] отчёта [reportId] во временном каталоге SDK. */
    private fun annotatedCopyTarget(context: Context, reportId: String, screenshot: Int): File =
        tempFile(context, "$reportId.$screenshot.annotated.jpg")

    /**
     * Лежит ли [file] во временном каталоге SDK. Только такие исходные скриншоты удаляются
     * после сборки: стратегию снимка может подставить приложение-хозяин, и её файл не наш.
     */
    fun isSdkTempFile(context: Context, file: File): Boolean {
        val dir = File(context.cacheDir, SDK_TEMP_DIR)
        return runCatching { file.canonicalFile.startsWith(dir.canonicalFile) }.getOrDefault(false)
    }

    /**
     * Согласия для источника без диалога согласий (запись экрана): центральная политика плюс
     * сохранённый локальный выбор — тот же набор, с которым открывается диалог пузыря, и то же,
     * что у iOS `IosConsent.resolveCategories`. Файлы `extra` и дамп потоков собираются так же,
     * как у остальных источников.
     */
    fun storedConsentCategories(): List<String> {
        val seed = ReportPolicyResolver.resolveSeed(createConsentStore())
        return ConsentSelectionMapper.fromChecks(ConsentSelectionMapper.toChecks(seed)).consentCategories
    }

    /**
     * Собирает пакет. Сборка не отменяется вместе с экраном-источником ([NonCancellable]):
     * закрытый посреди записи экран не должен оставить отчёт недописанным. SDK выключен
     * ([ReportsRuntime.isStarted] = `false`) — [BuildResult.Failed], старым путём ничего
     * не отправляется.
     *
     * При неудаче [ReportDraft.temporaryFiles] удаляются здесь: [ReportBuilder] оставляет их
     * вызывающему, а Android-источник повторить сборку не может — экран закрывается. Без этого
     * запись экрана и кадры копились бы в `cacheDir` (старый путь удалял их в любом исходе).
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
     * Сообщение об итоге: собран — «сохранено, отправляем» или «сохранено, нет связи»
     * (отправит очередь при подключении); не собран — локализованная строка, причина — в лог,
     * сырым текстом исключения пользователю не показывается.
     */
    fun messageFor(result: BuildResult): String = when (result) {
        is BuildResult.Built -> if (isConnected()) Strings.issueSavedSending else Strings.issueSavedNotConnected
        is BuildResult.Failed -> {
            logError(TAG, "report build failed: ${result.reason}", result.cause)
            Strings.reportSaveFailed
        }
    }

    /**
     * Показывает [messageFor] на главном потоке через контекст приложения: экран мог уже
     * закрыться, а его scope — отмениться. Итог уже собранного отчёта всё равно сообщается.
     */
    suspend fun showResult(context: Context, result: BuildResult) {
        val message = messageFor(result)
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
