package io.snapbug.sdk.debugfeedback.annotation

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.markNumberAt

/**
 * Comments typed into the mark cards, one line per mark, for the report description:
 * `#N: comment`, where N is the number drawn in the mark's badge on the screenshot
 * ([markNumberAt]). Every mark is the same red now, so a color no longer tells them apart.
 *
 * Only numbered marks (arrows and rects) carry a comment field; marks with a blank or
 * missing comment are skipped. Empty string when there is nothing to list.
 */
internal fun markCommentSummary(annotations: List<Annotation>): String =
    annotations.mapIndexedNotNull { index, annotation ->
        val label = when (annotation) {
            is Annotation.Arrow -> annotation.label
            is Annotation.Rect -> annotation.label
            else -> null
        }
        if (label.isNullOrBlank()) return@mapIndexedNotNull null
        val number = markNumberAt(annotations, index) ?: return@mapIndexedNotNull null
        "#$number: $label"
    }.joinToString("\n")

/** The report description: the typed description first, then [markCommentSummary]. */
internal fun reportDescriptionWithMarkComments(description: String, annotations: List<Annotation>): String {
    val summary = markCommentSummary(annotations)
    return buildString {
        if (description.isNotBlank()) append(description)
        if (summary.isNotBlank()) {
            if (isNotEmpty()) append("\n\n")
            append(summary)
        }
    }
}
