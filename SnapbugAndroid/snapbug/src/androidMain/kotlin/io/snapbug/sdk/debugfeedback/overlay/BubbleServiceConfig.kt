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
    /**
     * Channel this service used before [channelId]; deleted on start. A channel's importance cannot change once
     * created, so making the notification quieter needs a new id, and the old channel must go so users do not see
     * two entries in the app's notification settings.
     */
    val legacyChannelId: String? = null,
    val notificationId: Int,
    val notificationTitle: String,
    val notificationText: String,
    val notificationIcon: Int = android.R.drawable.ic_dialog_info,
    // Bright end of the idle gradient (design tokens: primaryContainer).
    val bubbleIdleColor: Int = SnapbugColors.primaryContainer.toArgb(),
    val bubbleIdleEmoji: String = "\uD83D\uDC1E", // legacy default; idle glyph is now Canvas-drawn
    /**
     * No longer read: a tap while recording always stops it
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
     * A tap on the bubble opens the action menu ([BaseBubbleService.buildMenuItems]) instead of
     * snapshot -> sheet. `false` is the SDK: there the report entry is a shake, and the bubble only lives
     * while recording. `true` is RecorderApp: it is minimized, the person is in another app and sees only
     * the bubble, so the action choice has to be right on it. Hold 0.5 s / 2 s and tap-to-"Stop"
     * during recording behave the same in both modes.
     */
    val tapOpensMenu: Boolean = false,
)
