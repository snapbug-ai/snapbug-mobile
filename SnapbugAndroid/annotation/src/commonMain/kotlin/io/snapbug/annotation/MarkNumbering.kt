package io.snapbug.annotation

/**
 * A mark's number is its position in the screenshot's list + 1: the same "#N" as in the annotation
 * list and the same index as in the manifest's `ann_<screenshot>_<index>`. Only arrows and rects
 * draw a numbered badge; other types take a number but don't draw it.
 */
fun markNumberAt(annotations: List<Annotation>, index: Int): Int? =
    annotations.getOrNull(index)
        ?.takeIf { it is Annotation.Arrow || it is Annotation.Rect }
        ?.let { index + 1 }

/** Where to draw the badge (image pixels): the arrow's tail (the head points at the bug); the rect's corner. */
fun markBadgeAnchor(annotation: Annotation): Pair<Float, Float>? = when (annotation) {
    is Annotation.Arrow -> annotation.fromX to annotation.fromY
    is Annotation.Rect -> annotation.x to annotation.y
    else -> null
}

/** Badge radius as a fraction of the image's longer side (shared by all platform renderers). */
const val BADGE_RADIUS_RATIO = 0.022f

/**
 * The same number for consumers that know a mark only by its type name in the manifest /
 * `task.json` (`arrow`, `rect`, …). Number = list position + 1; only arrows and rects get a badge.
 */
fun isNumberedMarkType(type: String): Boolean = type.lowercase().let { it == "arrow" || it == "rect" }

/**
 * Badge anchor from manifest geometry: the arrow's tail (`from`), the rect's top-left corner.
 * A rect may have been dragged right to left, hence min, as in [Annotation.Rect] (x, y).
 */
fun markBadgeAnchor(type: String, fromX: Float, fromY: Float, toX: Float, toY: Float): Pair<Float, Float>? =
    when (type.lowercase()) {
        "arrow" -> fromX to fromY
        "rect" -> minOf(fromX, toX) to minOf(fromY, toY)
        else -> null
    }

/** Badge fill: the arrow's color; rects and arrows without a color default to red. */
fun markBadgeFillArgb(annotation: Annotation): Int =
    (annotation as? Annotation.Arrow)?.colorArgb?.takeIf { it != 0 } ?: BADGE_DEFAULT_FILL

const val BADGE_DEFAULT_FILL: Int = 0xFFFF0000.toInt()
const val BADGE_DIGIT_LIGHT: Int = 0xFFFFFFFF.toInt()
const val BADGE_DIGIT_DARK: Int = 0xFF1A1A1A.toInt()

/** Fill luminance above which a white digit is unreadable (white, yellow, orange). */
const val BADGE_LIGHT_FILL_LUMINANCE = 0.6f

/** Perceived luminance of an ARGB color, 0..1 (Rec. 601 weights, no gamma linearization). */
fun perceivedLuminance(argb: Int): Float {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
}

/** Digit color on a badge filled with [fillArgb]: dark on light fills, white otherwise. */
fun badgeDigitArgb(fillArgb: Int): Int =
    if (perceivedLuminance(fillArgb) > BADGE_LIGHT_FILL_LUMINANCE) BADGE_DIGIT_DARK else BADGE_DIGIT_LIGHT
