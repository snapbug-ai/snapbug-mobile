package io.snapbug.sdk.debugfeedback.internal

/** A bubble hold longer than this takes a screenshot on release (Android, and the iOS system default). */
internal const val BUBBLE_HOLD_SCREENSHOT_MS = 500L

/** A still hold up to this point from touch-down starts screen recording instead of a screenshot. */
internal const val BUBBLE_HOLD_RECORD_MS = 2_000L

/**
 * Bubble hold phase, shared by Android and iOS. What happens before [BUBBLE_HOLD_SCREENSHOT_MS]
 * (tap, drag) is up to the platform; from [begin] on, this class decides.
 *
 * Released before [BUBBLE_HOLD_RECORD_MS]: screenshot. Held until then without moving the finger
 * further than [dragThresholdSq] from the touch point: recording (the caller runs the timer and
 * calls [recordTimeout]); releasing after that does nothing. Moved the finger after [begin]: changed
 * their mind, neither screenshot nor recording.
 */
internal class BubbleHold(private val dragThresholdSq: Float) {

    enum class Release { SCREENSHOT, NOTHING }

    private var downX = 0f
    private var downY = 0f
    private var active = false
    private var moved = false
    private var recorded = false

    /** The hold counts; [x], [y] is the original touch point. */
    fun begin(x: Float, y: Float) {
        downX = x
        downY = y
        active = true
        moved = false
        recorded = false
    }

    fun move(x: Float, y: Float) {
        if (!active || moved) return
        val dx = x - downX
        val dy = y - downY
        if (dx * dx + dy * dy > dragThresholdSq) moved = true
    }

    /** @return `true` if it's time to start recording: the finger hasn't moved. */
    fun recordTimeout(): Boolean {
        if (!active || moved || recorded) return false
        recorded = true
        return true
    }

    fun release(): Release {
        if (!active) return Release.NOTHING
        active = false
        return if (moved || recorded) Release.NOTHING else Release.SCREENSHOT
    }

    /** The system took the gesture away: do nothing. */
    fun cancel() {
        active = false
    }
}
