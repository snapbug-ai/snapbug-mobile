package io.snapbug.annotation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import java.io.ByteArrayOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

actual fun renderAnnotations(
    imageBytes: ByteArray,
    annotations: List<Annotation>,
): ByteArray? {
    val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return null
    val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    bitmap.recycle()
    if (result == null) return null
    try {
        drawAnnotations(result, annotations)
        return toJpeg(result)
    } finally {
        result.recycle()
    }
}

/**
 * Рисует [annotations] (в пиксельных координатах) прямо на [target]; [target] должен быть
 * изменяемым (например `copy(ARGB_8888, true)`). Для вызывающих, у которых картинка уже
 * декодирована: не нужно кодировать её в байты ради [renderAnnotations] и декодировать снова.
 */
fun drawAnnotations(target: Bitmap, annotations: List<Annotation>) {
    val canvas = Canvas(target)
    val bw = target.width.toFloat()
    val bh = target.height.toFloat()

    // Scale visual elements relative to image size
    val ref = max(bw, bh)
    val strokeW = ref * 0.011f
    val arrowHeadLength = ref * 0.057f
    val arrowHeadAngle = Math.toRadians(28.0)
    val strokePaint = Paint().apply {
        color = android.graphics.Color.RED
        style = Paint.Style.STROKE
        strokeWidth = strokeW
        isAntiAlias = true
    }
    val fillPaint = Paint().apply {
        color = android.graphics.Color.RED
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    // White ring under every arrow — same ratio as the on-screen canvas (see HALO_WIDTH_RATIO).
    val haloArgb = AnnotationMarkHaloColor.toArgb()
    val haloShaftPaint = Paint().apply {
        color = haloArgb
        style = Paint.Style.STROKE
        strokeWidth = haloWidthFor(strokeW)
        isAntiAlias = true
    }
    val haloHeadPaint = Paint().apply {
        color = haloArgb
        style = Paint.Style.STROKE
        strokeWidth = haloHeadOutlineWidthFor(strokeW)
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }
    val blurPaint = Paint().apply {
        color = android.graphics.Color.argb(128, 128, 128, 128)
        style = Paint.Style.FILL
    }

    for (annotation in annotations) {
        when (annotation) {
            is Annotation.Arrow -> {
                val arrowColor = if (annotation.colorArgb != 0) annotation.colorArgb else android.graphics.Color.RED
                strokePaint.color = arrowColor
                fillPaint.color = arrowColor

                val fx = annotation.fromX
                val fy = annotation.fromY
                val tx = annotation.toX
                val ty = annotation.toY
                val angle = atan2((ty - fy).toDouble(), (tx - fx).toDouble())
                val path = Path().apply {
                    moveTo(tx, ty)
                    lineTo(
                        tx - arrowHeadLength * cos(angle - arrowHeadAngle).toFloat(),
                        ty - arrowHeadLength * sin(angle - arrowHeadAngle).toFloat(),
                    )
                    lineTo(
                        tx - arrowHeadLength * cos(angle + arrowHeadAngle).toFloat(),
                        ty - arrowHeadLength * sin(angle + arrowHeadAngle).toFloat(),
                    )
                    close()
                }
                canvas.drawLine(fx, fy, tx, ty, haloShaftPaint)
                canvas.drawPath(path, haloHeadPaint)
                canvas.drawLine(fx, fy, tx, ty, strokePaint)
                canvas.drawPath(path, fillPaint)

                strokePaint.color = android.graphics.Color.RED
                fillPaint.color = android.graphics.Color.RED
            }

            is Annotation.Rect -> {
                val left = annotation.x
                val top = annotation.y
                val right = annotation.x + annotation.width
                val bottom = annotation.y + annotation.height
                canvas.drawRect(left, top, right, bottom, strokePaint)
            }

            is Annotation.Blur -> {
                val left = annotation.x
                val top = annotation.y
                val right = annotation.x + annotation.width
                val bottom = annotation.y + annotation.height
                canvas.drawRect(left, top, right, bottom, blurPaint)
            }

            is Annotation.TextLabel -> {
                // Text labels are not rendered on the image;
                // they are sent as separate description metadata.
            }
        }
    }

    drawMarkBadges(canvas, annotations, ref)
}

/** Numbered circle on top of each arrow/rect, so "Mark N" matches the picture. */
private fun drawMarkBadges(canvas: Canvas, annotations: List<Annotation>, ref: Float) {
    val badgeRadius = ref * BADGE_RADIUS_RATIO
    val badgeFill = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    val badgeText = Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        textSize = badgeRadius * 1.2f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    annotations.forEachIndexed { index, annotation ->
        val number = markNumberAt(annotations, index) ?: return@forEachIndexed
        val (cx, cy) = markBadgeAnchor(annotation) ?: return@forEachIndexed
        badgeFill.color = markBadgeFillArgb(annotation)
        badgeText.color = badgeDigitArgb(badgeFill.color)
        canvas.drawCircle(cx, cy, badgeRadius, badgeFill)
        val baseline = cy - (badgeText.descent() + badgeText.ascent()) / 2f
        canvas.drawText(number.toString(), cx, baseline, badgeText)
    }
}

private fun toJpeg(bitmap: Bitmap): ByteArray {
    val stream = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
    return stream.toByteArray()
}
