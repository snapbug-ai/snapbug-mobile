package io.snapbug.sdk.debugfeedback.annotation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.renderAnnotations
import java.io.ByteArrayOutputStream

internal fun renderAnnotationsOnBitmap(
    bitmap: Bitmap,
    annotations: List<Annotation>,
): Bitmap {
    if (annotations.isEmpty()) return bitmap
    val stream = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
    val result = renderAnnotations(stream.toByteArray(), annotations) ?: return bitmap
    return BitmapFactory.decodeByteArray(result, 0, result.size) ?: bitmap
}
