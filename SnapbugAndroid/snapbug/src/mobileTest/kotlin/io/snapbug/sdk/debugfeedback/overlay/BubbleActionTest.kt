package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** No bubble menu: a touch result maps straight to an action. */
class BubbleActionTest {

    private val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)

    @Test
    fun `tap — screenshot and report sheet`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertEquals(BubbleAction.OPEN_REPORT, bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false))
    }

    @Test
    fun `half-second hold — also the sheet`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertEquals(BubbleAction.OPEN_REPORT, bubbleActionFor(gesture.onUp(), isRecording = false, overDismissTarget = false))
    }

    @Test
    fun `hold until recording — release does nothing`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        assertTrue(gesture.onLongPressTimeout())
        assertTrue(gesture.onRecordTimeout())
        assertEquals(BubbleAction.NONE, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false))
    }

    @Test
    fun `tap while recording — stop`() {
        // Holds aren't armed during recording: a touch is always a tap.
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertEquals(BubbleAction.STOP_RECORDING, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false))
    }

    @Test
    fun `drag past the close target snaps to the edge and onto it hides`() {
        gesture.onDown(100f, 100f, longPressEnabled = true)
        gesture.onMove(300f, 900f)
        val up = gesture.onUp()
        assertEquals(BubbleAction.SNAP_TO_EDGE, bubbleActionFor(up, isRecording = false, overDismissTarget = false))
        assertEquals(BubbleAction.DISMISS, bubbleActionFor(up, isRecording = false, overDismissTarget = true))
    }

    @Test
    fun `while recording there is no close target and a bubble dropped there snaps to the edge`() {
        assertFalse(showsDismissTarget(isRecording = true))
        assertTrue(showsDismissTarget(isRecording = false))
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        gesture.onMove(300f, 900f)
        assertEquals(BubbleAction.SNAP_TO_EDGE, bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = true))
    }

    @Test
    fun `close target catches the bubble center within the capture radius`() {
        assertTrue(isOverDismissTarget(540f, 2000f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertTrue(isOverDismissTarget(540f + 90f, 2000f - 120f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertFalse(isOverDismissTarget(540f + 110f, 2000f - 120f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
        assertFalse(isOverDismissTarget(100f, 600f, targetCenterX = 540f, targetCenterY = 2000f, captureRadius = 150f))
    }

    @Test
    fun `menu mode — tap opens the menu and hold is still a screenshot`() {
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
    fun `menu mode — tap while recording still stops`() {
        assertFalse(gesture.onDown(100f, 100f, longPressEnabled = false))
        assertEquals(
            BubbleAction.STOP_RECORDING,
            bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false, tapOpensMenu = true),
        )
    }
}
