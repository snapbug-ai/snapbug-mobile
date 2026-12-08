package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SNA-268: меню пузыря нет — итог касания сразу превращается в действие. */
class BubbleActionTest {

    private val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)

    @Test
    fun `тап — снимок и шторка отчёта`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleAction.OPEN_REPORT, bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false))
    }

    @Test
    fun `удержание пол-секунды — тоже шторка`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleAction.OPEN_REPORT, bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false))
    }

    @Test
    fun `удержание до записи — отпускание ничего не делает`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertTrue(gesture.onRecordTimeout())
        assertEquals(BubbleAction.NONE, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false))
    }

    @Test
    fun `тап во время записи — стоп`() {
        // Во время записи удержание не взводится: касание всегда тап.
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertEquals(BubbleAction.STOP_RECORDING, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false))
    }

    @Test
    fun `перетаскивание мимо крестика — к краю и на крестик — скрыть`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(300f, 900f)
        val up = gesture.onUp()
        assertEquals(BubbleAction.SNAP_TO_EDGE, bubbleActionFor(up, isRecording = false, overDismissTarget = false))
        assertEquals(BubbleAction.DISMISS, bubbleActionFor(up, isRecording = false, overDismissTarget = true))
    }

    @Test
    fun `во время записи крестика нет и брошенный на его место пузырь едет к краю`() {
        assertFalse(showsDismissTarget(isRecording = true))
        assertTrue(showsDismissTarget(isRecording = false))
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        gesture.onMove(300f, 900f)
        assertEquals(BubbleAction.SNAP_TO_EDGE, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = true))
    }

    @Test
    fun `крестик ловит центр пузыря в радиусе захвата`() {
        assertTrue(isOverDismissTarget(540f, 2000f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertTrue(isOverDismissTarget(540f + 90f, 2000f - 120f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertFalse(isOverDismissTarget(540f + 110f, 2000f - 120f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertFalse(isOverDismissTarget(100f, 600f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
    }

    @Test
    fun `режим меню — тап открывает меню и удержание по-прежнему снимок`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(
            BubbleAction.TOGGLE_MENU,
            bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false, tapOpensMenu = true),
        )
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(
            BubbleAction.OPEN_REPORT,
            bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false, tapOpensMenu = true),
        )
    }

    @Test
    fun `режим меню — тап во время записи всё равно стоп`() {
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertEquals(
            BubbleAction.STOP_RECORDING,
            bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false, tapOpensMenu = true),
        )
    }
}
