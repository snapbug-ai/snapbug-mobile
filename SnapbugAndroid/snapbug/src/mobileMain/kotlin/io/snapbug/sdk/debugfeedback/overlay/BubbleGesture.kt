package io.snapbug.sdk.debugfeedback.overlay

import io.snapbug.sdk.debugfeedback.internal.BubbleHold

/**
 * Разбор одного касания пузыря: тап, перетаскивание или удержание.
 *
 * Удержание засчитывается по таймеру, пока палец стоит на месте (сдвиг не больше
 * [dragThresholdSq]). Ушёл дальше порога до таймера — это перетаскивание. Дальше решает
 * [BubbleHold]: отпустил до второго таймера — снимок, додержал без движения — запись экрана.
 * После засчитанного удержания пузырь не едет. Что делать с итогом касания — [bubbleActionFor].
 *
 * Таймеры ведёт вызывающий: первый ставит на [onDown] (если [onDown] вернул `true`) и по
 * срабатыванию зовёт [onLongPressTimeout]; вернул `true` — ставит второй и по нему зовёт
 * [onRecordTimeout]. Оба снимает на любом исходе.
 */
internal class BubbleGesture(private val dragThresholdSq: Float) {

    sealed interface Move {
        /** Палец в пределах порога или жест уже отдан удержанию. */
        data object None : Move

        /** Перетаскивание: смещение от точки касания. [started] — первый шаг за порогом. */
        data class Drag(val dx: Float, val dy: Float, val started: Boolean) : Move
    }

    enum class Up { TAP, DRAG_END, SCREENSHOT, CONSUMED }

    private val hold = BubbleHold(dragThresholdSq)
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressed = false
    private var longPressArmed = false

    /** @return `true`, если для этого касания нужно завести таймер удержания. */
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

    /** @return `true`, если удержание засчитано: отклик пальцу и таймер записи. */
    fun onLongPressTimeout(): Boolean {
        if (!longPressArmed || dragging || longPressed) return false
        longPressed = true
        longPressArmed = false
        hold.begin(downX, downY)
        return true
    }

    /** @return `true`, если палец додержал на месте и пора включать запись экрана. */
    fun onRecordTimeout(): Boolean = longPressed && hold.recordTimeout()

    fun onUp(): Up {
        longPressArmed = false
        return when {
            longPressed -> if (hold.release() == BubbleHold.Release.SCREENSHOT) Up.SCREENSHOT else Up.CONSUMED
            dragging -> Up.DRAG_END
            else -> Up.TAP
        }
    }

    /** Жест отобран системой: тапом это не считается, начатое перетаскивание доводим. */
    fun onCancel(): Up {
        longPressArmed = false
        hold.cancel()
        return if (dragging && !longPressed) Up.DRAG_END else Up.CONSUMED
    }
}

/**
 * Что сервис пузыря делает по итогу касания. В SDK меню нет (SNA-268): тап — сразу отчёт.
 * У RecorderApp пузырь — единственный вход поверх чужого приложения, поэтому тап там
 * открывает меню действий ([BubbleServiceConfig.tapOpensMenu]).
 */
internal enum class BubbleAction {
    /** Снимок экрана → шторка отчёта: тап (без меню) и удержание 0,5 с. */
    OPEN_REPORT,

    /** Тап при [BubbleServiceConfig.tapOpensMenu]: открыть/закрыть меню пузыря. */
    TOGGLE_MENU,

    /** Тап во время записи экрана: стоп → шторка с видео. */
    STOP_RECORDING,

    /** Перетаскивание закончено мимо крестика: к ближайшему краю. */
    SNAP_TO_EDGE,

    /** Перетаскивание закончено на крестике: пузырь скрыт (вернуть — шейком). Не во время записи. */
    DISMISS,

    NONE,
}

/**
 * Показывать ли крестик-мишень, пока пузырь тащат. Во время записи — нет: пузырь тогда
 * единственная кнопка «Стоп», и спрятанный пузырь бросил бы запись без хозяина.
 */
internal fun showsDismissTarget(isRecording: Boolean): Boolean = !isRecording

/**
 * Итог касания [up] → действие. [overDismissTarget] — центр пузыря над крестиком внизу экрана
 * в момент отпускания ([isOverDismissTarget]); при отмене жеста системой (`onCancel`) его не
 * передают: случайно отобранный жест пузырь не прячет. Во время записи крестика нет
 * ([showsDismissTarget]) — брошенный куда угодно пузырь просто едет к краю. [tapOpensMenu] —
 * режим RecorderApp: тап вне записи открывает меню; удержание 0,5 с остаётся быстрым снимком.
 */
internal fun bubbleActionFor(
    up: BubbleGesture.Up,
    isRecording: Boolean,
    overDismissTarget: Boolean,
    tapOpensMenu: Boolean = false,
): BubbleAction =
    when (up) {
        BubbleGesture.Up.TAP -> when {
            // Во время записи тап — всегда «Стоп», и в режиме меню: так запись кончается одним касанием.
            isRecording -> BubbleAction.STOP_RECORDING
            tapOpensMenu -> BubbleAction.TOGGLE_MENU
            else -> BubbleAction.OPEN_REPORT
        }
        // Удержание во время записи не взводится вовсе (longPressEnabled = false), снимка тут не бывает.
        BubbleGesture.Up.SCREENSHOT -> BubbleAction.OPEN_REPORT
        BubbleGesture.Up.DRAG_END ->
            if (overDismissTarget && showsDismissTarget(isRecording)) BubbleAction.DISMISS else BubbleAction.SNAP_TO_EDGE
        BubbleGesture.Up.CONSUMED -> BubbleAction.NONE
    }
