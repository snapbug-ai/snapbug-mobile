package io.snapbug.sdk.debugfeedback.internal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BubbleHoldTest {

    private val hold = BubbleHold(dragThresholdSq = 25f * 25f)

    @Test
    fun releaseBeforeTwoSecondsTakesScreenshot() {
        hold.begin(100f, 100f)
        hold.move(104f, 103f) // дрожание пальца
        assertEquals(BubbleHold.Release.SCREENSHOT, hold.release())
        assertFalse(hold.recordTimeout(), "запоздавший таймер после отпускания запись не включает")
    }

    @Test
    fun heldStillTwoSecondsStartsRecordingAndReleaseDoesNothing() {
        hold.begin(100f, 100f)
        hold.move(103f, 98f)
        assertTrue(hold.recordTimeout())
        assertFalse(hold.recordTimeout(), "запись включается один раз")
        assertEquals(BubbleHold.Release.NOTHING, hold.release())
    }

    @Test
    fun movingAfterHoldCancelsBothScreenshotAndRecording() {
        hold.begin(100f, 100f)
        hold.move(140f, 100f)
        assertFalse(hold.recordTimeout())
        assertEquals(BubbleHold.Release.NOTHING, hold.release())
    }

    @Test
    fun cancelledGestureDoesNothing() {
        hold.begin(100f, 100f)
        hold.cancel()
        assertFalse(hold.recordTimeout())
        assertEquals(BubbleHold.Release.NOTHING, hold.release())
    }
}
