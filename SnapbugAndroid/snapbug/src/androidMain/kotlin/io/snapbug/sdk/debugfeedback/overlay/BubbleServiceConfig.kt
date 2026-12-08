package io.snapbug.sdk.debugfeedback.overlay

import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugColors

/**
 * Configuration for [BaseBubbleService].
 *
 * Each concrete subclass provides its own config via [BaseBubbleService.createConfig].
 */
data class BubbleServiceConfig(
    val channelId: String,
    val notificationId: Int,
    val notificationTitle: String,
    val notificationText: String,
    val notificationIcon: Int = android.R.drawable.ic_dialog_info,
    // Bright end of the idle gradient (design tokens: Flow accent).
    val bubbleIdleColor: Int = SnapbugColors.primaryContainer.toArgb(),
    val bubbleIdleEmoji: String = "\uD83D\uDC1E", // legacy default; idle glyph is now Canvas-drawn
    /**
     * No longer read: since SNA-268 a tap while recording always stops it
     * ([BaseBubbleService.onBubbleTapWhileRecording]) — there is no menu to open instead.
     * Kept so existing subclasses' configs still compile.
     */
    val tapWhileRecordingStops: Boolean = false,
    /**
     * Foreground-service types this service re-declares while a recording is running,
     * or `null` when the recording happens somewhere else and the type must not change.
     *
     * Services that capture the mic themselves (RecorderApp's bubble) must run as
     * `mediaProjection|microphone` on Android 14+, otherwise the while-in-use RECORD_AUDIO
     * permission is muted as soon as the recorded app takes the foreground. Services that
     * only host the bubble (the SDK's `specialUse` one) leave this `null` — passing a type
     * that the manifest does not declare throws at `startForeground`.
     */
    val recordingForegroundServiceTypes: Int? = null,
    /**
     * Тап по пузырю открывает меню действий ([BaseBubbleService.buildMenuItems]) вместо
     * снимка → шторки. `false` — SDK (SNA-268): там вход в отчёт — шейк, пузырь только на время
     * записи. `true` — RecorderApp: он свёрнут, человек в чужом приложении и видит только
     * пузырь, так что выбор действия нужен прямо на нём. Удержание 0,5 с / 2 с и тап-«Стоп»
     * во время записи работают одинаково в обоих режимах.
     */
    val tapOpensMenu: Boolean = false,
)
