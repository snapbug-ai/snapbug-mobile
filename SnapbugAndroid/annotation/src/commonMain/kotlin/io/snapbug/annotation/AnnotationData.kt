package io.snapbug.annotation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AnnotationDataType {
    @SerialName("arrow") ARROW,
    @SerialName("rect") RECT,
    @SerialName("blur") BLUR,
    @SerialName("text") TEXT,
}

@Serializable
data class NormalizedGeometry(
    val fromX: Float,
    val fromY: Float,
    val toX: Float,
    val toY: Float,
)

@Serializable
data class AnnotationData(
    val id: String,
    val type: AnnotationDataType,
    val color: String? = null,     // hex "#RRGGBB"
    val geometry: NormalizedGeometry,
    val label: String? = null,
    val text: String? = null,
)

// ---------------------------------------------------------------------------
// Converters
// ---------------------------------------------------------------------------

private fun Int.toHexColor(): String {
    val r = (this shr 16) and 0xFF
    val g = (this shr 8) and 0xFF
    val b = this and 0xFF
    return "#${r.hexByte()}${g.hexByte()}${b.hexByte()}"
}

private fun Int.hexByte(): String {
    val s = this.toString(16).uppercase()
    return if (s.length == 1) "0$s" else s
}

/**
 * Normalizes a pixel coordinate into [0..1] image space.
 *
 * Guards against non-finite output: a zero/non-finite divisor OR a non-finite
 * numerator (an upstream Infinity/NaN coordinate, e.g. from a degenerate
 * canvas→image mapping) would yield Infinity/NaN, which crashes
 * kotlinx.serialization because JSON forbids non-finite floating-point values.
 * In any such degenerate case the coordinate collapses to 0f rather than
 * producing garbage that aborts encoding. The contract is absolute: a
 * [NormalizedGeometry] must never hold a non-finite value.
 */
private fun Float.normalizedBy(dimension: Float): Float {
    if (dimension <= 0f || !dimension.isFinite()) return 0f
    val result = this / dimension
    return if (result.isFinite()) result else 0f
}

private fun String.toArgbColor(): Int {
    val hex = removePrefix("#")
    val r = hex.substring(0, 2).toInt(16)
    val g = hex.substring(2, 4).toInt(16)
    val b = hex.substring(4, 6).toInt(16)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Converts an [Annotation] (canvas/pixel-space) to an [AnnotationData] (normalized [0..1] coords).
 */
fun Annotation.toAnnotationData(imageWidth: Float, imageHeight: Float, id: String): AnnotationData =
    when (this) {
        is Annotation.Arrow -> AnnotationData(
            id = id,
            type = AnnotationDataType.ARROW,
            color = if (colorArgb != 0) colorArgb.toHexColor() else null,
            geometry = NormalizedGeometry(
                fromX = fromX.normalizedBy(imageWidth),
                fromY = fromY.normalizedBy(imageHeight),
                toX = toX.normalizedBy(imageWidth),
                toY = toY.normalizedBy(imageHeight),
            ),
            label = label,
        )

        is Annotation.Rect -> AnnotationData(
            id = id,
            type = AnnotationDataType.RECT,
            geometry = NormalizedGeometry(
                fromX = x.normalizedBy(imageWidth),
                fromY = y.normalizedBy(imageHeight),
                toX = (x + width).normalizedBy(imageWidth),
                toY = (y + height).normalizedBy(imageHeight),
            ),
            label = label,
        )

        is Annotation.Blur -> AnnotationData(
            id = id,
            type = AnnotationDataType.BLUR,
            geometry = NormalizedGeometry(
                fromX = x.normalizedBy(imageWidth),
                fromY = y.normalizedBy(imageHeight),
                toX = (x + width).normalizedBy(imageWidth),
                toY = (y + height).normalizedBy(imageHeight),
            ),
        )

        is Annotation.TextLabel -> AnnotationData(
            id = id,
            type = AnnotationDataType.TEXT,
            geometry = NormalizedGeometry(
                fromX = x.normalizedBy(imageWidth),
                fromY = y.normalizedBy(imageHeight),
                toX = x.normalizedBy(imageWidth),
                toY = y.normalizedBy(imageHeight),
            ),
            text = text,
        )
    }

/**
 * Converts an [AnnotationData] (normalized [0..1] coords) back to an [Annotation] (canvas/pixel-space).
 */
fun AnnotationData.toAnnotation(canvasWidth: Float, canvasHeight: Float): Annotation {
    val g = geometry
    return when (type) {
        AnnotationDataType.ARROW -> Annotation.Arrow(
            fromX = g.fromX * canvasWidth,
            fromY = g.fromY * canvasHeight,
            toX = g.toX * canvasWidth,
            toY = g.toY * canvasHeight,
            label = label,
            colorArgb = color?.toArgbColor() ?: 0,
        )

        AnnotationDataType.RECT -> Annotation.Rect(
            x = g.fromX * canvasWidth,
            y = g.fromY * canvasHeight,
            width = (g.toX - g.fromX) * canvasWidth,
            height = (g.toY - g.fromY) * canvasHeight,
            label = label,
        )

        AnnotationDataType.BLUR -> Annotation.Blur(
            x = g.fromX * canvasWidth,
            y = g.fromY * canvasHeight,
            width = (g.toX - g.fromX) * canvasWidth,
            height = (g.toY - g.fromY) * canvasHeight,
        )

        AnnotationDataType.TEXT -> Annotation.TextLabel(
            x = g.fromX * canvasWidth,
            y = g.fromY * canvasHeight,
            text = text ?: "",
        )
    }
}

// ---------------------------------------------------------------------------
// Export helper
// ---------------------------------------------------------------------------

/**
 * Converts [annotations] from normalized coordinates to pixel-space [Annotation] objects,
 * then calls [renderAnnotations] to bake them onto [originalBytes].
 *
 * @return baked image bytes, or null if rendering fails.
 */
fun exportBakedImage(
    originalBytes: ByteArray,
    annotations: List<AnnotationData>,
    imageWidth: Int,
    imageHeight: Int,
): ByteArray? {
    val pixelAnnotations = annotations.map { it.toAnnotation(imageWidth.toFloat(), imageHeight.toFloat()) }
    return renderAnnotations(originalBytes, pixelAnnotations)
}
