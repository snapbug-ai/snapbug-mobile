package io.snapbug.annotation

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeJoin
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.Path
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.TextLine
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

actual fun renderAnnotations(
    imageBytes: ByteArray,
    annotations: List<Annotation>,
): ByteArray? {
    val original = Image.makeFromEncoded(imageBytes) ?: return null
    val bw = original.width.toFloat()
    val bh = original.height.toFloat()

    val surface = Surface.makeRasterN32Premul(original.width, original.height)
    val canvas = surface.canvas
    canvas.drawImage(original, 0f, 0f)

    val ref = max(bw, bh)
    val strokeW = ref * 0.011f
    val arrowHeadLength = ref * 0.057f
    val arrowHeadAngle = Math.toRadians(28.0)

    val strokePaint = Paint().apply {
        color = org.jetbrains.skia.Color.RED
        mode = PaintMode.STROKE
        strokeWidth = strokeW
        isAntiAlias = true
    }
    val fillPaint = Paint().apply {
        color = org.jetbrains.skia.Color.RED
        mode = PaintMode.FILL
        isAntiAlias = true
    }

    // White ring under every arrow — same ratio as the on-screen canvas (see HALO_WIDTH_RATIO).
    val haloArgb = AnnotationMarkHaloColor.toArgb()
    val haloShaftPaint = Paint().apply {
        color = haloArgb
        mode = PaintMode.STROKE
        strokeWidth = haloWidthFor(strokeW)
        isAntiAlias = true
    }
    val haloHeadPaint = Paint().apply {
        color = haloArgb
        mode = PaintMode.STROKE
        strokeWidth = haloHeadOutlineWidthFor(strokeW)
        strokeJoin = PaintStrokeJoin.ROUND
        isAntiAlias = true
    }

    for (annotation in annotations) {
        when (annotation) {
            is Annotation.Arrow -> {
                val arrowColor = if (annotation.colorArgb != 0) annotation.colorArgb else org.jetbrains.skia.Color.RED
                strokePaint.color = arrowColor
                fillPaint.color = arrowColor

                val fx = annotation.fromX
                val fy = annotation.fromY
                val tx = annotation.toX
                val ty = annotation.toY
                val angle = atan2((ty - fy).toDouble(), (tx - fx).toDouble())
                val lx = tx - arrowHeadLength * cos(angle - arrowHeadAngle).toFloat()
                val ly = ty - arrowHeadLength * sin(angle - arrowHeadAngle).toFloat()
                val rx = tx - arrowHeadLength * cos(angle + arrowHeadAngle).toFloat()
                val ry = ty - arrowHeadLength * sin(angle + arrowHeadAngle).toFloat()
                val path = Path.makeFromSVGString("M$tx $ty L$lx $ly L$rx $ry Z")
                canvas.drawLine(fx, fy, tx, ty, haloShaftPaint)
                canvas.drawPath(path, haloHeadPaint)
                canvas.drawLine(fx, fy, tx, ty, strokePaint)
                canvas.drawPath(path, fillPaint)

                strokePaint.color = org.jetbrains.skia.Color.RED
                fillPaint.color = org.jetbrains.skia.Color.RED
            }

            is Annotation.Rect -> {
                val left = annotation.x
                val top = annotation.y
                val right = annotation.x + annotation.width
                val bottom = annotation.y + annotation.height
                canvas.drawRect(Rect.makeLTRB(left, top, right, bottom), strokePaint)
            }

            is Annotation.Blur -> {
                val left = annotation.x
                val top = annotation.y
                val right = annotation.x + annotation.width
                val bottom = annotation.y + annotation.height
                canvas.save()
                canvas.clipRect(Rect.makeLTRB(left, top, right, bottom))
                val blurFilter = ImageFilter.makeBlur(25f, 25f, FilterTileMode.CLAMP)
                val blurredPaint = Paint().apply { imageFilter = blurFilter }
                canvas.drawImage(original, 0f, 0f, blurredPaint)
                canvas.restore()
            }

            is Annotation.TextLabel -> {
                // Text labels are not rendered on the image;
                // they are sent as separate description metadata.
            }
        }
    }

    drawMarkBadges(canvas, annotations, ref)

    val snapshot = surface.makeImageSnapshot()
    val result = snapshot.encodeToData(EncodedImageFormat.PNG)?.bytes
    snapshot.close()
    surface.close()
    original.close()
    return result
}

/** Numbered circle on top of each arrow/rect, so "Mark N" matches the picture. */
private fun drawMarkBadges(canvas: org.jetbrains.skia.Canvas, annotations: List<Annotation>, ref: Float) {
    val badgeRadius = ref * BADGE_RADIUS_RATIO
    val badgeFillPaint = Paint().apply { mode = PaintMode.FILL; isAntiAlias = true }
    val badgeTextPaint = Paint().apply {
        mode = PaintMode.FILL
        isAntiAlias = true
    }
    val badgeTypeface = FontMgr.default.matchFamilyStyle(null, FontStyle.BOLD)
    val badgeFont = Font(badgeTypeface, badgeRadius * 1.2f)

    annotations.forEachIndexed { index, annotation ->
        val number = markNumberAt(annotations, index) ?: return@forEachIndexed
        val (cx, cy) = markBadgeAnchor(annotation) ?: return@forEachIndexed
        val fill = markBadgeFillArgb(annotation)
        badgeFillPaint.color = fill
        badgeTextPaint.color = badgeDigitArgb(fill)
        canvas.drawCircle(cx, cy, badgeRadius, badgeFillPaint)

        val textLine = TextLine.make(number.toString(), badgeFont)
        val metrics = badgeFont.metrics
        val textX = cx - textLine.width / 2f
        val textY = cy - (metrics.ascent + metrics.descent) / 2f
        canvas.drawTextLine(textLine, textX, textY, badgeTextPaint)
    }
}
