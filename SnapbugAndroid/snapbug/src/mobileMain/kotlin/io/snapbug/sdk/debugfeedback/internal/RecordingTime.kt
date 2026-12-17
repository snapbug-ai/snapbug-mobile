package io.snapbug.sdk.debugfeedback.internal

/** "m:ss" for the voice recording timer on the annotation screen. */
internal fun formatRecordingTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}

/** Voice recording on the annotation screen stops by itself, like the voice note from the menu. */
internal const val ANNOTATION_VOICE_MAX_SECONDS = 5 * 60

/** A markless clip shorter than this is an accidental double tap and is discarded. */
internal const val ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS = 500L
