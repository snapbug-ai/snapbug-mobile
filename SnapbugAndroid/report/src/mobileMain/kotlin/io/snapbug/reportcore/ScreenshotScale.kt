package io.snapbug.reportcore

/**
 * Pure sizing math for downscaling a captured screenshot before it is encoded — shared by
 * `debug-feedback`'s `ScreenshotCapture.kt` and `snapbug-lite`'s `LiteScreenshot.kt` so both
 * cap a full-resolution `decorView` capture at the same longest-side limit before writing any
 * bytes. A phone/tablet capture is easily 4K-class (e.g. 1440×3200); encoded uncompressed or
 * near-lossless, two copies (original + annotated) of that can alone exceed the License
 * Server inbox's 10 MiB package limit (`InboxRoutes.MAX_BODY_BYTES`) and get silently rejected
 * (413 → `DeliveryOutcome.Rejected` → deleted) while the user is told "Thanks, sent".
 */
@InternalSnapbugApi
object ScreenshotScale {

    /** `debug-feedback`'s original cap — kept as the single shared default. */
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
