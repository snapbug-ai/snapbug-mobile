package io.snapbug.sdk.debugfeedback.overlay

import io.snapbug.sdk.debugfeedback.internal.BubbleHold

/**
 * Parses a single bubble touch: tap, drag or hold.
 *
 * A hold counts on a timer while the finger stays put (moving no more than [dragThresholdSq]).
 * Moving past the threshold before the timer makes it a drag. Then [BubbleHold] decides: released
 * before the second timer — screenshot, held still — screen recording. After a counted hold the
 * bubble doesn't move. What to do with the result is [bubbleActionFor].
 *
 * The caller runs the timers: the first is set on [onDown] (if it returned `true`) and on firing
 * calls [onLongPressTimeout]; if that returns `true`, it sets the second and calls
 * [onRecordTimeout]. Both are cleared on any outcome.
 */
internal class BubbleGesture(private val dragThresholdSq: Float) {

    sealed interface Move {
        /** The finger is within the threshold, or the gesture already belongs to the hold. */
        data object None : Move

        /** Drag: offset from the touch point. [started] marks the first step past the threshold. */
        data class Drag(val dx: Float, val dy: Float, val started: Boolean) : Move
    }

    enum class Up { TAP, DRAG_END, SCREENSHOT, CONSUMED }

    private val hold = BubbleHold(dragThresholdSq)
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressed = false
    private var longPressArmed = false

    /** @return `true` if a hold timer should be started for this touch. */
    fun onDown(x: Float, y: Float, longPressEnabled: Boolean): Boolean {
        downX = x
        downY = y
        dragging = false
        longPressed = false
        longPressArmed = longPressEnabled
        hold.cancel()
        return longPressEnabled
    }

    fun onMove(x: Float, y: Float): Move {
        if (longPressed) {
            hold.move(x, y)
            return Move.None
        }
        val dx = x - downX
        val dy = y - downY
        var started = false
        if (!dragging && dx * dx + dy * dy > dragThresholdSq) {
            dragging = true
            longPressArmed = false
            started = true
        }
        return if (dragging) Move.Drag(dx, dy, started) else Move.None
    }

    /** @return `true` if the hold counts: haptic feedback and the recording timer. */
    fun onLongPressTimeout(): Boolean {
        if (!longPressArmed || dragging || longPressed) return false
        longPressed = true
        longPressArmed = false
        hold.begin(downX, downY)
        return true
    }

    /** @return `true` if the finger held still long enough to start screen recording. */
    fun onRecordTimeout(): Boolean = longPressed && hold.recordTimeout()

    fun onUp(): Up {
        longPressArmed = false
        return when {
            longPressed -> if (hold.release() == BubbleHold.Release.SCREENSHOT) Up.SCREENSHOT else Up.CONSUMED
            dragging -> Up.DRAG_END
            else -> Up.TAP
        }
    }

    /** The system took the gesture: it's not a tap, but a started drag is finished. */
    fun onCancel(): Up {
        longPressArmed = false
        hold.cancel()
        return if (dragging && !longPressed) Up.DRAG_END else Up.CONSUMED
    }
}

/**
 * What the bubble service does with a touch result. The SDK has no menu: a tap opens the report
 * right away. In RecorderApp the bubble is the only entry point over another app, so a tap opens
 * the action menu there ([BubbleServiceConfig.tapOpensMenu]).
 */
internal enum class BubbleAction {
    /** Screenshot → report sheet: a tap (without menu) or a 0.5 s hold. */
    OPEN_REPORT,

    /** A tap with [BubbleServiceConfig.tapOpensMenu]: open/close the bubble menu. */
    TOGGLE_MENU,

    /** A tap during screen recording: stop → sheet with the video. */
    STOP_RECORDING,

    /** Drag ended away from the dismiss target: snap to the nearest edge. */
    SNAP_TO_EDGE,

    /** Drag ended on the dismiss target: the bubble is hidden (a shake brings it back). Not during recording. */
    DISMISS,

    NONE,
}

/**
 * Whether to show the dismiss target while the bubble is dragged. Not during recording: the bubble
 * is then the only "Stop" button, and hiding it would orphan the recording.
 */
internal fun showsDismissTarget(isRecording: Boolean): Boolean = !isRecording

/**
 * Touch result [up] → action. [overDismissTarget] means the bubble center was over the target at
 * release ([isOverDismissTarget]); it isn't passed when the system cancels the gesture (`onCancel`),
 * so an accidentally stolen gesture doesn't hide the bubble. During recording there's no target
 * ([showsDismissTarget]): a bubble dropped anywhere just snaps to the edge. [tapOpensMenu] is the
 * RecorderApp mode: a tap outside recording opens the menu; the 0.5 s hold stays a quick screenshot.
 */
internal fun bubbleActionFor(
    up: BubbleGesture.Up,
    isRecording: Boolean,
    overDismissTarget: Boolean,
    tapOpensMenu: Boolean = false,
): BubbleAction =
    when (up) {
        BubbleGesture.Up.TAP -> when {
            // During recording a tap is always "Stop", even in menu mode, so recording ends with one touch.
            isRecording -> BubbleAction.STOP_RECORDING
            tapOpensMenu -> BubbleAction.TOGGLE_MENU
            else -> BubbleAction.OPEN_REPORT
        }
        // Holds aren't armed during recording (longPressEnabled = false), so no screenshot here.
        BubbleGesture.Up.SCREENSHOT -> BubbleAction.OPEN_REPORT
        BubbleGesture.Up.DRAG_END ->
            if (overDismissTarget && showsDismissTarget(isRecording)) BubbleAction.DISMISS else BubbleAction.SNAP_TO_EDGE
        BubbleGesture.Up.CONSUMED -> BubbleAction.NONE
    }
