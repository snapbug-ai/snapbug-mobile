package io.snapbug.sdk.debugfeedback.internal

/** «m:ss» для таймера записи голоса на экране аннотации. */
internal fun formatRecordingTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}

/** Запись голоса на экране аннотации обрывается сама — как и голосовая заметка из меню. */
internal const val ANNOTATION_VOICE_MAX_SECONDS = 5 * 60

/** Клип короче этого без отметки — случайное двойное нажатие, выбрасывается (спека v2). */
internal const val ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS = 500L
