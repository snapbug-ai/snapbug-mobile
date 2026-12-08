package io.snapbug.sdk.debugfeedback.internal

/** Удержание пузыря дольше этого — снимок при отпускании (Android и системный дефолт iOS). */
internal const val BUBBLE_HOLD_SCREENSHOT_MS = 500L

/** Удержание без движения до этого момента от касания — запись экрана, снимка не будет. */
internal const val BUBBLE_HOLD_RECORD_MS = 2_000L

/**
 * Фаза удержания пузыря — общая для Android и iOS: что было до [BUBBLE_HOLD_SCREENSHOT_MS] (тап,
 * перетаскивание), решает платформа, а с момента [begin] — этот класс.
 *
 * Отпустил до [BUBBLE_HOLD_RECORD_MS] — снимок. Додержал до него, не сдвинув палец дальше
 * [dragThresholdSq] от точки касания, — запись (таймер ведёт вызывающий и зовёт [recordTimeout]),
 * отпускание после этого ничего не делает. Сдвинул палец после [begin] — передумал: ни снимка, ни
 * записи.
 */
internal class BubbleHold(private val dragThresholdSq: Float) {

    enum class Release { SCREENSHOT, NOTHING }

    private var downX = 0f
    private var downY = 0f
    private var active = false
    private var moved = false
    private var recorded = false

    /** Удержание засчитано; [x], [y] — точка исходного касания. */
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

    /** @return `true`, если пора включать запись: палец всё ещё на месте. */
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

    /** Жест отобран системой — ничего не делаем. */
    fun cancel() {
        active = false
    }
}
