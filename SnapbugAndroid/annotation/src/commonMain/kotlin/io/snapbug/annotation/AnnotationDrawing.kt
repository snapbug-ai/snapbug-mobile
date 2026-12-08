package io.snapbug.annotation

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import io.snapbug.tokens.SnapbugAnnotationColors
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// Drawing constants
internal const val MIN_DRAG_DISTANCE = 20f
internal const val ARROW_HEAD_LENGTH = 24f
internal val ARROW_HEAD_ANGLE = kotlin.math.PI / 6.4 // ~28 degrees
internal const val STROKE_WIDTH = 4f
internal const val ARROW_TAP_THRESHOLD = 40f

/**
 * Width of the white halo under an arrow shaft, as a multiple of the arrow's stroke width.
 * One ratio for every place an arrow is drawn — the on-screen canvas ([drawAnnotationMapped])
 * and the baked PNG/JPEG (`renderAnnotations` / `drawAnnotations`) — so the mark looks the same
 * in the app, the report package and the Jira export.
 */
internal const val HALO_WIDTH_RATIO = 2f

/** Halo ratio for the selected arrow on the canvas — replaces the old colored glow. */
internal const val SELECTED_HALO_WIDTH_RATIO = 3.5f

/** Halo shaft width for an arrow drawn with [strokeWidth]. */
internal fun haloWidthFor(strokeWidth: Float, ratio: Float = HALO_WIDTH_RATIO): Float = strokeWidth * ratio

/**
 * Outline width of the halo around the (filled) arrow head: the part of the halo that sticks
 * out beyond the shaft, so the head gets the same visible ring as the shaft.
 */
internal fun haloHeadOutlineWidthFor(strokeWidth: Float, ratio: Float = HALO_WIDTH_RATIO): Float =
    haloWidthFor(strokeWidth, ratio) - strokeWidth

/**
 * The one color every new mark is drawn in (design token `annotation.mark`). The screen has no
 * color picker any more: a single bright red reads on almost any screenshot, and the white
 * [AnnotationMarkHaloColor] ring keeps it readable on the rest.
 */
internal val AnnotationMarkColor: Color = SnapbugAnnotationColors.mark

/** Ring drawn under an arrow so it stays visible on red/busy backgrounds (`annotation.markHalo`). */
internal val AnnotationMarkHaloColor: Color = SnapbugAnnotationColors.markHalo

/**
 * Color a mark is drawn in: its own `colorArgb` (old drafts, re-opened reports keep theirs),
 * or [AnnotationMarkColor] when it carries none (`0`).
 */
internal fun markColorOf(annotation: Annotation): Color =
    if (annotation.colorArgb != 0) Color(annotation.colorArgb) else AnnotationMarkColor

/**
 * A new arrow in image-pixel space, in [AnnotationMarkColor] and without a comment — the
 * comment is typed later in the mark's card, never in a dialog.
 */
internal fun newArrow(start: Offset, end: Offset, voiceClip: Int? = null): Annotation.Arrow =
    Annotation.Arrow(
        fromX = start.x, fromY = start.y,
        toX = end.x, toY = end.y,
        label = null,
        colorArgb = AnnotationMarkColor.toArgb(),
        voiceClip = voiceClip,
    )

internal val textLabelStyle = TextStyle(
    color = Color.White,
    fontSize = 18.sp,
)

internal const val BADGE_CANVAS_RADIUS = 22f

internal val badgeTextStyle = TextStyle(
    color = Color.White,
    fontSize = 14.sp,
    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
)

/**
 * Draw an annotation converting from image-space to canvas-space using the mapping.
 *
 * An arrow is drawn twice: first in [haloColor] ([haloWidthFor] wide shaft plus a
 * [haloHeadOutlineWidthFor] outline round the head), then in its own [color] on top — a contrast ring instead of the old colored glow.
 * `haloColor = null` skips the ring.
 */
internal fun DrawScope.drawAnnotationMapped(
    annotation: Annotation,
    color: Color,
    textMeasurer: TextMeasurer,
    mapping: ImageMapping?,
    strokeWidth: Float = STROKE_WIDTH,
    textLabelBgColor: Color = Color(0xCC000000),
    number: Int? = null,
    haloColor: Color? = AnnotationMarkHaloColor,
    haloWidthRatio: Float = HALO_WIDTH_RATIO,
) {
    if (mapping == null) return
    when (annotation) {
        is Annotation.Arrow -> {
            val from = Offset(
                mapping.imageToCanvasX(annotation.fromX),
                mapping.imageToCanvasY(annotation.fromY),
            )
            val to = Offset(
                mapping.imageToCanvasX(annotation.toX),
                mapping.imageToCanvasY(annotation.toY),
            )
            val angle = atan2(
                (to.y - from.y).toDouble(),
                (to.x - from.x).toDouble(),
            )
            val path = Path().apply {
                moveTo(to.x, to.y)
                lineTo(
                    to.x - ARROW_HEAD_LENGTH * cos(angle - ARROW_HEAD_ANGLE).toFloat(),
                    to.y - ARROW_HEAD_LENGTH * sin(angle - ARROW_HEAD_ANGLE).toFloat(),
                )
                lineTo(
                    to.x - ARROW_HEAD_LENGTH * cos(angle + ARROW_HEAD_ANGLE).toFloat(),
                    to.y - ARROW_HEAD_LENGTH * sin(angle + ARROW_HEAD_ANGLE).toFloat(),
                )
                close()
            }
            if (haloColor != null) {
                drawLine(
                    color = haloColor,
                    start = from,
                    end = to,
                    strokeWidth = haloWidthFor(strokeWidth, haloWidthRatio),
                )
                drawPath(path, haloColor, style = Stroke(width = haloHeadOutlineWidthFor(strokeWidth, haloWidthRatio), join = StrokeJoin.Round))
            }
            drawLine(
                color = color,
                start = from,
                end = to,
                strokeWidth = strokeWidth,
            )
            drawPath(path, color)
        }

        is Annotation.Rect -> {
            val topLeft = Offset(
                mapping.imageToCanvasX(annotation.x),
                mapping.imageToCanvasY(annotation.y),
            )
            val bottomRight = Offset(
                mapping.imageToCanvasX(annotation.x + annotation.width),
                mapping.imageToCanvasY(annotation.y + annotation.height),
            )
            drawRect(
                color = color,
                topLeft = topLeft,
                size = Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y),
                style = Stroke(width = STROKE_WIDTH),
            )
        }

        is Annotation.Blur -> {
            val topLeft = Offset(
                mapping.imageToCanvasX(annotation.x),
                mapping.imageToCanvasY(annotation.y),
            )
            val bottomRight = Offset(
                mapping.imageToCanvasX(annotation.x + annotation.width),
                mapping.imageToCanvasY(annotation.y + annotation.height),
            )
            drawRect(
                color = Color.Gray.copy(alpha = 0.5f),
                topLeft = topLeft,
                size = Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y),
            )
        }

        is Annotation.TextLabel -> {
            val pos = Offset(
                mapping.imageToCanvasX(annotation.x),
                mapping.imageToCanvasY(annotation.y),
            )
            val measured = textMeasurer.measure(annotation.text, textLabelStyle)
            val padding = 8f
            drawRoundRect(
                color = textLabelBgColor,
                topLeft = Offset(
                    pos.x - padding,
                    pos.y - measured.size.height - padding,
                ),
                size = Size(
                    measured.size.width + padding * 2,
                    measured.size.height + padding * 2,
                ),
                cornerRadius = CornerRadius(padding),
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(pos.x, pos.y - measured.size.height),
            )
        }
    }

    if (number != null) {
        val anchor = markBadgeAnchor(annotation) ?: return
        val center = Offset(mapping.imageToCanvasX(anchor.first), mapping.imageToCanvasY(anchor.second))
        drawCircle(color = color, radius = BADGE_CANVAS_RADIUS, center = center)
        val digit = Color(badgeDigitArgb(color.copy(alpha = 1f).toArgb()))
        val measured = textMeasurer.measure(number.toString(), badgeTextStyle.copy(color = digit))
        drawText(
            measured,
            topLeft = Offset(center.x - measured.size.width / 2f, center.y - measured.size.height / 2f),
        )
    }
}
