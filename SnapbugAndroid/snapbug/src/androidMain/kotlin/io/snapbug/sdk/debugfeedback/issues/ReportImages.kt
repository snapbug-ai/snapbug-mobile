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
 * Decodes [bytes] downsampled (`inSampleSize`, a power of two) so the image is no
 * smaller than [reqWidth]×[reqHeight]; `reqHeight <= 0` — only the width limits. The list can
 * be long and the screenshot full-screen: without downsampling each cell would hold a full
 * frame in memory. `null` — the bytes don't decode or memory ran out. Call off the main
 * thread.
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
 * The report image for the report screen: the rendered copy of screenshot [index], and if the package
 * doesn't have it — the original with this frame's annotations drawn by the same renderer ([drawAnnotations])
 * that produced the rendered copies at assembly. Width — no more than needed for [maxWidthPx].
 * `null` — the report has no screenshot or the package can't be read.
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
        // Geometry in the manifest is normalized — it is mapped using the size of the already downsampled image.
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
                // Better without the overlay than without the image.
                logError(TAG, "annotations render failed for ${report.reportId}", e)
            }
        }
        bitmap
    }
}
