package io.snapbug.annotation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Maps between canvas-space (UI pixels) and image-space (image pixels).
 */
internal class ImageMapping(
    val fitScale: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    fun canvasToImageX(x: Float): Float = (x - offsetX) / fitScale
    fun canvasToImageY(y: Float): Float = (y - offsetY) / fitScale
    fun imageToCanvasX(x: Float): Float = x * fitScale + offsetX
    fun imageToCanvasY(y: Float): Float = y * fitScale + offsetY
}

internal fun computeImageMapping(imageWidth: Int, imageHeight: Int, canvasSize: Size): ImageMapping? {
    // A non-positive canvas OR image dimension makes fitScale 0 (or non-finite),
    // and canvasToImage then divides by it → Infinity/NaN coordinates that crash
    // strict-JSON serialization downstream. Treat any such degenerate layout as
    // "not ready" (the old `== Size.Zero` check missed a half-zero canvas).
    if (canvasSize.width <= 0f || canvasSize.height <= 0f) return null
    if (imageWidth <= 0 || imageHeight <= 0) return null
    val bw = imageWidth.toFloat()
    val bh = imageHeight.toFloat()
    val fitScale = min(canvasSize.width / bw, canvasSize.height / bh)
    if (!fitScale.isFinite() || fitScale <= 0f) return null
    val displayedW = bw * fitScale
    val displayedH = bh * fitScale
    val offsetX = (canvasSize.width - displayedW) / 2f
    val offsetY = (canvasSize.height - displayedH) / 2f
    return ImageMapping(fitScale, offsetX, offsetY)
}

/** Distance from point [p] to line segment [a]-[b]. */
internal fun pointToSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a
    val ap = p - a
    val t = ((ap.x * ab.x + ap.y * ab.y) / (ab.x * ab.x + ab.y * ab.y)).coerceIn(0f, 1f)
    val proj = Offset(a.x + t * ab.x, a.y + t * ab.y)
    val dx = p.x - proj.x
    val dy = p.y - proj.y
    return sqrt(dx * dx + dy * dy)
}
