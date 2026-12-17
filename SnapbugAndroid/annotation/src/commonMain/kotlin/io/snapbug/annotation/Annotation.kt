package io.snapbug.annotation

/**
 * Platform-independent annotation model. Coordinates are in image-pixel-space
 * (0..imageWidth, 0..imageHeight).
 */
sealed interface Annotation {
    /** ARGB color used to draw this annotation. 0 means "use default". */
    val colorArgb: Int get() = 0

    /** Index of the voice clip recorded while this mark was drawn; `null` means no voice. */
    val voiceClip: Int? get() = null

    data class Arrow(
        val fromX: Float, val fromY: Float,
        val toX: Float, val toY: Float,
        val label: String? = null,
        override val colorArgb: Int = 0,
        override val voiceClip: Int? = null,
    ) : Annotation

    data class Rect(
        val x: Float, val y: Float, val width: Float, val height: Float,
        val label: String? = null,
        override val voiceClip: Int? = null,
    ) : Annotation
    data class Blur(val x: Float, val y: Float, val width: Float, val height: Float) : Annotation
    data class TextLabel(val x: Float, val y: Float, val text: String) : Annotation
}

/** The same mark with another voice clip; types without voice are returned unchanged. */
fun Annotation.withVoiceClip(clip: Int?): Annotation = when (this) {
    is Annotation.Arrow -> copy(voiceClip = clip)
    is Annotation.Rect -> copy(voiceClip = clip)
    else -> this
}

enum class AnnotationTool { ARROW, RECT, BLUR, TEXT }
