package io.snapbug.sdk.debugfeedback.askai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.exportBakedImage
import io.snapbug.annotation.toAnnotationData
import java.io.ByteArrayOutputStream
import java.io.File

/** Bakes [annotations] into the screenshot, downscales for vision, returns a temp PNG path. */
internal fun bakeAnnotatedScreenshotForAsk(
    originalBytes: ByteArray,
    annotations: List<Annotation>,
    srcWidth: Int,
    srcHeight: Int,
    cacheDir: File,
): String {
    val baked = if (annotations.isEmpty()) {
        originalBytes
    } else {
        val data = annotations.mapIndexed { index, annotation ->
            annotation.toAnnotationData(
                imageWidth = srcWidth.toFloat(),
                imageHeight = srcHeight.toFloat(),
                id = "ann_$index",
            )
        }
        exportBakedImage(originalBytes, data, srcWidth, srcHeight) ?: originalBytes
    }
    val scaled = downscalePng(baked, maxDim = 1280)
    val outFile = File(cacheDir, "snapbug-ask-screenshot.png")
    outFile.writeBytes(scaled)
    return outFile.absolutePath
}

/** Decodes [bytes], scales so the longest side is <= [maxDim], re-encodes PNG. */
private fun downscalePng(bytes: ByteArray, maxDim: Int): ByteArray {
    val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
    val longest = maxOf(src.width, src.height)
    val out = if (longest <= maxDim) {
        src
    } else {
        val ratio = maxDim.toFloat() / longest
        Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
    val stream = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.PNG, 100, stream)
    return stream.toByteArray()
}
