package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BubbleGestureTest {

    private val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)

    @Test
    fun `короткое касание без движения — тап`() {
        assertTrue(gesture.onDown(100f, 100f, longPressEnabled = true))
        assertEquals(BubbleGesture.Move.None, gesture.onMove(105f, 103f))
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
    }

    @Test
    fun `удержание и отпускание до двух секунд — снимок`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(104f, 102f) // дрожание пальца в пределах порога
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Up.SCREENSHOT, gesture.onUp())
    }

    @Test
    fun `удержание без движения две секунды — запись, отпускание поглощается`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        gesture.onMove(103f, 104f)
        assertTrue(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onUp())
    }

    @Test
    fun `после удержания движение пузырь не двигает и отменяет и снимок, и запись`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Move.None, gesture.onMove(300f, 300f))
        assertFalse(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onUp())
    }

    @Test
    fun `таймер записи без засчитанного удержания не срабатывает`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertFalse(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
        assertFalse(gesture.onRecordTimeout())
    }

    @Test
    fun `начали тащить до таймера — снимка нет, это перетаскивание`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        val first = gesture.onMove(140f, 100f)
        assertIs<BubbleGesture.Move.Drag>(first)
        assertTrue(first.started)
        assertFalse(gesture.onLongPressTimeout())
        val next = gesture.onMove(160f, 120f)
        assertEquals(BubbleGesture.Move.Drag(60f, 20f, started = false), next)
        assertEquals(BubbleGesture.Up.DRAG_END, gesture.onUp())
    }

    @Test
    fun `во время записи долгое нажатие выключено — удержание остаётся тапом`() {
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertFalse(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
    }

    @Test
    fun `запоздавший таймер после отпускания не снимает`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
        assertFalse(gesture.onLongPressTimeout())
    }

    @Test
    fun `отмена жеста не считается тапом, но перетаскивание доводится`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onCancel())

        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(200f, 100f)
        assertEquals(BubbleGesture.Up.DRAG_END, gesture.onCancel())
    }
}
