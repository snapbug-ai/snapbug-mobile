package io.snapbug.annotation

/**
 * How an annotation presents itself in a list: glyph, type name and its own comment.
 *
 * Shared because both the Compose list and the iOS UIKit chip strip describe the same
 * annotations, and the two had already drifted — iOS showed bare glyphs where Compose showed
 * localized type names, and used a different colour fallback.
 */
data class AnnotationDisplay(
    val typeIcon: String,
    val typeName: String,
    val subtitle: String?,
)

fun Annotation.display(strings: AnnotationScreenStrings): AnnotationDisplay = when (this) {
    is Annotation.Arrow -> AnnotationDisplay("↗", strings.typeArrow, label)
    is Annotation.Rect -> AnnotationDisplay("▭", strings.typeRectangle, label)
    is Annotation.Blur -> AnnotationDisplay("▓", strings.typeBlur, null)
    is Annotation.TextLabel -> AnnotationDisplay("T", strings.typeText, text)
}

/** The comment attached to this annotation, for the shapes that can carry one. */
val Annotation.editableLabel: String?
    get() = when (this) {
        is Annotation.Arrow -> label
        is Annotation.Rect -> label
        else -> null
    }

/** Whether this annotation type accepts a comment. */
val Annotation.supportsLabel: Boolean
    get() = this is Annotation.Arrow || this is Annotation.Rect

/**
 * Colour to draw with: the annotation's own, or [fallbackArgb] when it carries none
 * (`colorArgb == 0`, e.g. `Rect`, which has no colour field in the model).
 */
fun Annotation.effectiveColorArgb(fallbackArgb: Int): Int =
    colorArgb.takeIf { it != 0 } ?: fallbackArgb

/** Colour used when an annotation carries none and the caller has no better default. */
const val FALLBACK_ANNOTATION_ARGB: Int = 0xFFFF0000.toInt()
