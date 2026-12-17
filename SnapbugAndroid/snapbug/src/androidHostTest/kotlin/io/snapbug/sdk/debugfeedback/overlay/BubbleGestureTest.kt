package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BubbleGestureTest {

    private val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)

    @Test
    fun `short touch without movement — tap`() {
        assertTrue(gesture.onDown(100f, 100f, longPressEnabled = true))
        assertEquals(BubbleGesture.Move.None, gesture.onMove(105f, 103f))
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
    }

    @Test
    fun `hold and release before two seconds — screenshot`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(104f, 102f) // finger jitter within the threshold
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Up.SCREENSHOT, gesture.onUp())
    }

    @Test
    fun `still hold for two seconds — recording and the release is consumed`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        gesture.onMove(103f, 104f)
        assertTrue(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onUp())
    }

    @Test
    fun `movement after a hold does not move the bubble and cancels both screenshot and recording`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Move.None, gesture.onMove(300f, 300f))
        assertFalse(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onUp())
    }

    @Test
    fun `recording timer does not fire without a registered hold`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertFalse(gesture.onRecordTimeout())
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
        assertFalse(gesture.onRecordTimeout())
    }

    @Test
    fun `drag started before the timer — no screenshot because it is a drag`() {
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
    fun `while recording long press is off — a hold stays a tap`() {
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertFalse(gesture.onLongPressTimeout())
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
    }

    @Test
    fun `a late timer after release does not capture`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleGesture.Up.TAP, gesture.onUp())
        assertFalse(gesture.onLongPressTimeout())
    }

    @Test
    fun `gesture cancel is not a tap but a drag is completed`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleGesture.Up.CONSUMED, gesture.onCancel())

        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(200f, 100f)
        assertEquals(BubbleGesture.Up.DRAG_END, gesture.onCancel())
    }
}
