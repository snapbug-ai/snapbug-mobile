@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.renderAnnotations
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.consent.IosConsent
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.overlay.isConnectedToDesktop
import io.snapbug.sdk.debugfeedback.video.toByteArray
import io.snapbug.sdk.debugfeedback.video.toNSData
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
 * Общие шаги iOS-источников отчёта (скриншот с аннотациями из `OverlayWindow`, видео-ревью из
 * `VideoFlowViewController`) на пути «черновик → пакет `.snapbug`» — iOS-двойник
 * `AndroidReportSubmission`: подготовка черновика с уборкой временных файлов, выбор
 * идентификатора, отрисованные копии и миниатюра, вызов [ReportsEngine.submit] и текст итога.
 *
 * Согласие на скриншоты здесь не проверяется: его применяет [ReportBuilder]. Всё, кроме
 * [messageFor], вызывается вне главного потока: здесь чтение, кодирование и запись файлов.
 * `UIImage` и `UIGraphicsImageRenderer` потокобезопасны и в фоне допустимы.
 */
internal object IosReportSubmission {

    private const val TAG = "IosReportSubmission"

    /** Подкаталог `NSTemporaryDirectory()`, куда SDK кладёт свои скриншоты, запись экрана и кадры. */
    private const val SDK_TEMP_DIR = "snapbug-debug-feedback/"

    private const val JPEG_QUALITY = 0.85

    /** Длинная сторона миниатюры: ячейка списка 56 pt, с запасом на плотность экрана. */
    private const val THUMBNAIL_MAX_SIDE = 256.0

    private const val THUMBNAIL_JPEG_QUALITY = 0.8

    /**
     * Временные файлы, накопленные источником до передачи черновика в сборку.
     * Файл добавляется сюда ДО записи: недописанный файл тоже должен быть удалён.
     */
    class TemporaryFiles {
        private val paths = mutableListOf<Path>()

        fun add(path: String) {
            paths += Path(path)
        }

        fun toList(): List<Path> = paths.toList()
    }

    /**
     * Подготовленный кадр видео-ревью: скриншот черновика и его аннотации в пикселях кадра.
     * [thumbnail] — миниатюра для списка отчётов, только у кадра с индексом 0.
     */
    class PreparedFrame(
        val screenshot: DraftScreenshot,
        val annotations: List<Annotation>,
        val width: Int,
        val height: Int,
        val thumbnail: ByteArray?,
    )

    /**
     * Итог отрисованной копии: [path] — записанная копия (`null` — аннотаций нет или
     * отрисовка/запись не удалась), [thumbnail] — миниатюра, если её просили.
     */
    private class AnnotatedCopy(val path: String?, val thumbnail: ByteArray?)

    /**
     * Подготовка черновика и сборка пакета одним шагом, безопасным для процесса хоста.
     *
     * [prepare] складывает каждый временный файл в переданный [TemporaryFiles] сразу, как тот
     * появился, и обязан передать в черновик `temporaryFiles = temporary.toList()`.
     *
     * - Исключение в [prepare] (хостовый `screenNameProvider`, сеть, декодирование) не
     *   вылетает наружу: ошибка уходит в лог, накопленные файлы удаляются, возвращается
     *   [BuildResult.Failed] — источник показывает `reportSaveFailed`.
     * - Отмена (экран закрыт во время подготовки) пробрасывается, но накопленные файлы тоже
     *   удаляются.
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
        } finally {
            if (!handedOver) deleteAll(temporary.toList())
        }
    }

    /**
     * Черновик отчёта со скриншотом из экрана аннотаций. [image] — скриншот, показанный на
     * экране аннотаций: по его размеру в пикселях нормализуются аннотации (координаты
     * аннотаций — в пикселях картинки, так же их рисует `renderAnnotations`) и с него снимается
     * миниатюра, если отрисованной копии нет. Исходный файл [screenshotPath] не
     * перезаписывается: разметка рисуется в отдельную копию, и в пакет уходят оба.
     *
     * Во временные файлы попадают файлы `extra`, отрисованная копия и исходный скриншот, если
     * он лежит во временном каталоге SDK.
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
        )
    }

    /**
     * Черновик голосовой заметки из меню пузыря: звук плюс снимок экрана, на котором её
     * начали, без аннотаций. Снимка может не быть (не снялся, не читается) — заметка всё равно
     * уходит, только звуком: ради звука её и записывали. Двойник Android `voiceNoteDraft`.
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
     * Кадр видео-ревью: из байтов кадра ([frameBytes], с десктопа приходят PNG) берутся размер,
     * JPEG без разметки (`<reportId>.<index>.jpg`; в пакете кадры лежат как `screenshots/N.jpg`)
     * и отрисованная копия с [annotations] (в пикселях кадра). `null` — кадр не декодируется
     * или не записывается; источник его пропускает.
     */
    fun prepareFrame(
        temporary: TemporaryFiles,
        reportId: String,
        index: Int,
        frameBytes: ByteArray,
        annotations: List<Annotation>,
    ): PreparedFrame? {
        val image = UIImage.imageWithData(frameBytes.toNSData()) ?: return null
        val width = pixelWidth(image)
        val height = pixelHeight(image)
        if (width <= 0 || height <= 0) return null
        val original = tempFile("$reportId.$index.jpg")
        temporary.add(original)
        val jpeg = UIImageJPEGRepresentation(image, JPEG_QUALITY) ?: return null
        if (!writeData(jpeg, original)) return null
        val target = annotatedCopyTarget(reportId, index)
        temporary.add(target)
        val annotated = writeAnnotatedCopy(image, frameBytes, annotations, target, withThumbnail = index == 0)
        return PreparedFrame(
            screenshot = DraftScreenshot(original = Path(original), annotated = annotated.path?.let { Path(it) }),
            annotations = annotations,
            width = width,
            height = height,
            thumbnail = annotated.thumbnail,
        )
    }

    /**
     * Идентификатор отчёта: `taskId` источника, если он годится в имя пакета
     * ([PackagePaths.isValidReportId]), иначе новый UUID. Сохранение `taskId` связывает пакет
     * с временными файлами, названными по нему (скриншот, файлы `extra`).
     */
    fun reportIdFor(taskId: String?): String =
        taskId?.takeIf { PackagePaths.isValidReportId(it) } ?: ReportDraftFactory.newReportId()

    /** Лежит ли [path] во временном каталоге SDK — только такие исходники удаляются после сборки. */
    fun isSdkTempFile(path: String): Boolean = path.startsWith(sdkTempDir())

    /**
     * Собирает пакет. Сборка не отменяется вместе с экраном-источником ([NonCancellable]):
     * закрытый посреди сборки экран не должен оставить отчёт недописанным. Среда отчётов не
     * запущена — [BuildResult.Failed], старым путём ничего не отправляется.
     *
     * При неудаче [ReportDraft.temporaryFiles] удаляются здесь: [ReportBuilder] оставляет их
     * вызывающему, а iOS-источник повторить сборку не может — экран закрывается.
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
     * Сообщение об итоге: собран — «сохранено, отправляем» или «сохранено, нет связи»
     * (отправит очередь при подключении); не собран — локализованная строка, причина — в лог,
     * сырым текстом исключения пользователю не показывается.
     */
    fun messageFor(result: BuildResult): String = when (result) {
        is BuildResult.Built -> if (isConnectedToDesktop()) Strings.issueSavedSending else Strings.issueSavedNotConnected
        is BuildResult.Failed -> {
            logError(TAG, "report build failed: ${result.reason}", result.cause)
            Strings.reportSaveFailed
        }
    }

    /**
     * Отрисованная копия: [annotations] рисуются тем же рендерером (`renderAnnotations`), что и
     * по старому пути, по байтам исходника [sourceBytes] и пишутся JPEG-ом в [target]. Файла
     * нет — аннотаций нет или отрисовка/запись не удалась: отчёт уходит без копии, а не
     * проваливается.
     *
     * При [withThumbnail] миниатюра снимается с отрисованной копии (разметка и размытие видны и
     * в списке), а если копии нет — с [source].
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
     * Миниатюра для списка отчётов: [source], уменьшенный до [THUMBNAIL_MAX_SIDE] по длинной
     * стороне, в JPEG. `null` — не удалось: отчёт уходит без миниатюры, а список показывает
     * заглушку. В пакет она попадает только с согласием на скриншоты (это решает [ReportBuilder]).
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

    /** [data] в [target] (каталог создаётся); при неудаче недописанный файл удаляется. */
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

    /** Файл [name] во временном каталоге SDK (каталог создаётся при записи). */
    private fun tempFile(name: String): String = sdkTempDir() + name

    /** Файл для отрисованной копии скриншота [screenshot] отчёта [reportId]. */
    private fun annotatedCopyTarget(reportId: String, screenshot: Int): String =
        tempFile("$reportId.$screenshot.annotated.jpg")

    private suspend fun deleteAll(paths: List<Path>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.IO + NonCancellable) {
            paths.forEach { path -> runCatching { SystemFileSystem.delete(path, mustExist = false) } }
        }
    }
}
