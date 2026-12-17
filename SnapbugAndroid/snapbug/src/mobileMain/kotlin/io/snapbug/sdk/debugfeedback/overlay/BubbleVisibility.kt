package io.snapbug.sdk.debugfeedback.overlay

/**
 * Whether the floating bubble is visible right now. Shared rule for Android and iOS.
 *
 * By default there's no bubble: shake, the notification action and the app icon shortcut open the
 * report sheet directly. The bubble appears only during screen recording — red, with a timer, tap
 * to stop — and goes away when recording ends. [alwaysShowBubble] (host option) keeps it on
 * screen at all times.
 *
 * In both modes the bubble hides while a Snapbug screen is in front ([snapbugScreenInFront]:
 * sheet, editor, Issues, Ask AI…), since the system overlay would otherwise cover their buttons
 * (on a Galaxy S10 the bubble landed on the sheet's ✕), and while capturing ([capturing]) so it
 * doesn't end up in the shot.
 */
internal fun bubbleVisible(
    alwaysShowBubble: Boolean,
    isRecording: Boolean,
    snapbugScreenInFront: Boolean,
    capturing: Boolean = false,
): Boolean = (alwaysShowBubble || isRecording) && !snapbugScreenInFront && !capturing

/**
 * Whether to arm bubble holds (0.5 s screenshot, 2 s recording). Only for an idle bubble: during
 * recording a touch is a tap (stop) or a drag; neither a screenshot nor a second recording makes
 * sense mid-recording. By default the bubble is visible only while recording, so holds only exist
 * in the "always show bubble" mode.
 */
internal fun bubbleHoldGesturesEnabled(isRecording: Boolean): Boolean = !isRecording

/**
 * Whether the bubble is shown when idle (not recording) — the "always on screen" mode of [bubbleVisible].
 *
 * The host asks for [alwaysShowBubble], or shake can't open the report ([shakeCanOpenReport] = `false`:
 * the host disabled `shakeToOpen`, the user turned off the shake toggle in the sheet, or there's no
 * accelerometer). Without shake many hosts have no way into Snapbug at all: RN/Flutter on iOS have
 * no quick action, the Android shortcut can be disabled (`registerHomeScreenShortcut = false`), and
 * the notification is invisible without `POST_NOTIFICATIONS`. Then the bubble is the only entry
 * point and stays on screen. The shake toggle changes at runtime, so this is read on every decision.
 */
internal fun bubbleShownWhenIdle(alwaysShowBubble: Boolean, shakeCanOpenReport: Boolean): Boolean =
    alwaysShowBubble || !shakeCanOpenReport

/**
 * Whether the "display over other apps" permission (Android `SYSTEM_ALERT_WINDOW`) is needed already
 * at overlay start. Only when the bubble is shown when idle ([bubbleShownWhenIdle]); otherwise
 * there's nothing to draw until the first recording, and shake, notification and shortcut open the
 * sheet without it. The overlay service starts either way; without permission it just doesn't draw.
 */
internal fun overlayPermissionNeededAtStart(alwaysShowBubble: Boolean, shakeCanOpenReport: Boolean): Boolean =
    bubbleShownWhenIdle(alwaysShowBubble, shakeCanOpenReport)

/**
 * Whether a deferred entry point (shortcut, notification button) is still fresh: the action waits
 * for the host to resume, but if it never resumed in time (host launch failed, the user left), it
 * must not fire minutes later on an accidental return to the app.
 */
internal fun pendingEntryFresh(createdAtMs: Long, nowMs: Long, ttlMs: Long = PENDING_ENTRY_TTL_MS): Boolean =
    nowMs >= createdAtMs && nowMs - createdAtMs <= ttlMs

/** How long a deferred entry point waits for the host to resume; covers an app cold start. */
internal const val PENDING_ENTRY_TTL_MS = 8_000L
