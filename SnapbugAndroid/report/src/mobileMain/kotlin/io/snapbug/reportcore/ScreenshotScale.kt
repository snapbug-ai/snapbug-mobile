package io.snapbug.reportcore

/**
 * Downscaling math for captured screenshots, shared by the full SDK and `snapbug-lite`. A
 * full-resolution capture (e.g. 1440×3200) encoded twice (original + annotated) can exceed the
 * server's 10 MiB package limit and be rejected after the user was told it was sent.
 */
@InternalSnapbugApi
object ScreenshotScale {

    const val DEFAULT_MAX_DIMENSION_PX: Int = 1280

    /**
     * The (width, height) to scale [width]x[height] down to so neither side exceeds
     * [maxDimensionPx], preserving aspect ratio. Returns [width] to [height] unchanged
     * (a no-op) when already within bounds — never upscales.
     */
    fun targetSize(width: Int, height: Int, maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX): Pair<Int, Int> {
        if (width <= maxDimensionPx && height <= maxDimensionPx) return width to height
        val scale = maxDimensionPx.toFloat() / maxOf(width, height)
        val scaledWidth = (width * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (height * scale).toInt().coerceAtLeast(1)
        return scaledWidth to scaledHeight
    }
}
