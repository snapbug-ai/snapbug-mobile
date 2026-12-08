package io.snapbug.sdk.debugfeedback.issues

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.snapbug.annotation.drawAnnotations
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import io.snapbug.sdk.debugfeedback.reports.ReportsEngine
import io.snapbug.reportcore.StoredReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "ReportImages"

/**
 * Декодирует [bytes] с уменьшением (`inSampleSize`, степень двойки) так, чтобы картинка была не
 * меньше [reqWidth]×[reqHeight]; `reqHeight <= 0` — ограничивает только ширина. Список может
 * быть длинным, а скриншот — во весь экран: без уменьшения каждая ячейка держала бы полный
 * кадр в памяти. `null` — байты не декодируются или не хватило памяти. Вызывать не на главном
 * потоке.
 */
internal fun decodeSampledBitmap(
    bytes: ByteArray,
    reqWidth: Int,
    reqHeight: Int = 0,
    mutable: Boolean = false,
): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        null
    } else {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
            inMutable = mutable
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
} catch (e: OutOfMemoryError) {
    logError(TAG, "decode: out of memory", e)
    null
}

private fun sampleSizeFor(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
    if (reqWidth <= 0) return 1
    var sample = 1
    while (width / (sample * 2) >= reqWidth && (reqHeight <= 0 || height / (sample * 2) >= reqHeight)) {
        sample *= 2
    }
    return sample
}

/**
 * Картинка отчёта для экрана отчёта: отрисованная копия скриншота [index], а если её в пакете
 * нет — оригинал с аннотациями этого кадра, дорисованными тем же рендерером ([drawAnnotations]),
 * что делал отрисованные копии при сборке. Ширина — не больше чем нужно для [maxWidthPx].
 * `null` — у отчёта нет скриншота или пакет не читается.
 */
internal suspend fun loadReportImage(engine: ReportsEngine, report: StoredReport, maxWidthPx: Int, index: Int = 0): Bitmap? {
    val manifest = report.manifest ?: return null
    val annotated = engine.readEntry(report.reportId, PackagePaths.annotatedScreenshot(index))
    if (annotated != null) {
        return withContext(Dispatchers.Default) { decodeSampledBitmap(annotated, maxWidthPx) }
    }
    val original = engine.readEntry(report.reportId, PackagePaths.screenshot(index)) ?: return null
    return withContext<Bitmap?>(Dispatchers.Default) {
        val bitmap = decodeSampledBitmap(original, maxWidthPx, mutable = true) ?: return@withContext null
        // Геометрия в манифесте нормализована — переводится по размеру уже уменьшенной картинки.
        val annotations = ReportDraftFactory.pixelAnnotationsOf(
            annotations = manifest.annotations,
            screenshot = index,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
        )
        if (annotations.isNotEmpty()) {
            try {
                drawAnnotations(bitmap, annotations)
            } catch (e: Exception) {
                // Без дорисовки лучше, чем без картинки.
                logError(TAG, "annotations render failed for ${report.reportId}", e)
            }
        }
        bitmap
    }
}
