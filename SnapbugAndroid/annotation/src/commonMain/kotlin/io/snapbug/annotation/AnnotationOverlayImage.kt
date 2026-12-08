package io.snapbug.annotation

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.Canvas

/**
 * Renders [image] with [annotations] drawn on top as a non-destructive overlay.
 *
 * If [annotations] is empty, the image is rendered directly without any Canvas overhead.
 * Otherwise a Canvas is layered on top (matching the Image size exactly) and each
 * [AnnotationData] is converted from normalized [0..1] coordinates to canvas-space and drawn.
 */
@Composable
fun AnnotationOverlayImage(
    image: ImageBitmap,
    annotations: List<AnnotationData>,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    if (annotations.isEmpty()) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
        return
    }

    val textMeasurer = rememberTextMeasurer()
    // Identity mapping — annotations are converted to canvas-space before drawing,
    // so no further coordinate transform is needed inside drawAnnotationMapped.
    val identityMapping = ImageMapping(fitScale = 1f, offsetX = 0f, offsetY = 0f)

    Box(modifier = modifier) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = contentScale,
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            for (data in annotations) {
                val annotation = data.toAnnotation(size.width, size.height)
                val color = data.color?.parseHexColor() ?: Color.Red
                drawAnnotationMapped(
                    annotation = annotation,
                    color = color,
                    textMeasurer = textMeasurer,
                    mapping = identityMapping,
                )
            }
        }
    }
}

/** Parses a "#RRGGBB" or "#AARRGGBB" hex string into a Compose [Color], or returns null on failure. */
private fun String.parseHexColor(): Color? = try {
    val hex = removePrefix("#")
    when (hex.length) {
        6 -> {
            val r = hex.substring(0, 2).toInt(16)
            val g = hex.substring(2, 4).toInt(16)
            val b = hex.substring(4, 6).toInt(16)
            Color(red = r / 255f, green = g / 255f, blue = b / 255f)
        }
        8 -> {
            val a = hex.substring(0, 2).toInt(16)
            val r = hex.substring(2, 4).toInt(16)
            val g = hex.substring(4, 6).toInt(16)
            val b = hex.substring(6, 8).toInt(16)
            Color(red = r / 255f, green = g / 255f, blue = b / 255f, alpha = a / 255f)
        }
        else -> null
    }
} catch (_: Exception) {
    null
}
