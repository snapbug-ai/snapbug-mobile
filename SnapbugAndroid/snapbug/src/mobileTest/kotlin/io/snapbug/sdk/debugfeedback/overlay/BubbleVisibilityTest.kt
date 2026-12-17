package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** By default the bubble shows only while recording; "always on screen" is an option. */
class BubbleVisibilityTest {

    @Test
    fun `by default there is no bubble until recording starts`() {
        assertFalse(bubbleVisible(alwaysShowBubble = false, isRecording = false, snapbugScreenInFront = false))
    }

    @Test
    fun `while recording the bubble is visible by default too`() {
        assertTrue(bubbleVisible(alwaysShowBubble = false, isRecording = true, snapbugScreenInFront = false))
    }

    @Test
    fun `recording ended — bubble goes away`() {
        val recording = bubbleVisible(alwaysShowBubble = false, isRecording = true, snapbugScreenInFront = false)
        val after = bubbleVisible(alwaysShowBubble = false, isRecording = false, snapbugScreenInFront = false)
        assertEquals(true to false, recording to after)
    }

    @Test
    fun `always-on-screen mode — bubble is visible without recording`() {
        assertTrue(bubbleVisible(alwaysShowBubble = true, isRecording = false, snapbugScreenInFront = false))
    }

    @Test
    fun `a Snapbug screen in front hides the bubble in any mode`() {
        // An always-on bubble covered the sheet's ✕ on a Galaxy S10.
        for (always in listOf(true, false)) {
            for (recording in listOf(true, false)) {
                assertFalse(
                    bubbleVisible(alwaysShowBubble = always, isRecording = recording, snapbugScreenInFront = true),
                    "always=$always recording=$recording",
                )
            }
        }
    }

    @Test
    fun `bubble is hidden during the screenshot`() {
        assertFalse(
            bubbleVisible(alwaysShowBubble = true, isRecording = false, snapbugScreenInFront = false, capturing = true),
        )
    }

    @Test
    fun `hold works only on an idle bubble — while recording only tap and drag`() {
        assertTrue(bubbleHoldGesturesEnabled(isRecording = false))
        assertFalse(bubbleHoldGesturesEnabled(isRecording = true))
        // Recording bubble: holds aren't armed, a touch means stop.
        val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)
        assertFalse(gesture.onDown(10f, 10f, longPressEnabled = bubbleHoldGesturesEnabled(isRecording = true)))
        assertFalse(gesture.onLongPressTimeout())
        assertEquals(
            BubbleAction.STOP_RECORDING,
            bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false),
        )
    }

    @Test
    fun `overlay permission at start is needed only for an idle on-screen bubble`() {
        assertFalse(overlayPermissionNeededAtStart(alwaysShowBubble = false, shakeCanOpenReport = true))
        assertTrue(overlayPermissionNeededAtStart(alwaysShowBubble = true, shakeCanOpenReport = true))
        // Shake can't open the report, so the bubble is the only entry point and needs the permission.
        assertTrue(overlayPermissionNeededAtStart(alwaysShowBubble = false, shakeCanOpenReport = false))
    }

    @Test
    fun `without shake the bubble stays on screen — otherwise there may be no entry point`() {
        // RN/Flutter on iOS have no quick action; Android may have no shortcut and no POST_NOTIFICATIONS.
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = false))
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = true, shakeCanOpenReport = false))
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = true, shakeCanOpenReport = true))
        assertFalse(bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = true))
    }

    @Test
    fun `shake toggle in the sheet switches the bubble live`() {
        fun idleVisible(shakeOn: Boolean) = bubbleVisible(
            alwaysShowBubble = bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = shakeOn),
            isRecording = false,
            snapbugScreenInFront = false,
        )
        // Shake turned off: the bubble appears; turned back on: it goes away (default mode).
        assertEquals(listOf(false, true, false), listOf(idleVisible(true), idleVisible(false), idleVisible(true)))
        // While the sheet is in front there's no bubble even with shake off; it appears once the sheet closes.
        assertFalse(
            bubbleVisible(
                alwaysShowBubble = bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = false),
                isRecording = false,
                snapbugScreenInFront = true,
            ),
        )
    }

    @Test
    fun `deferred entry point fires only shortly after the press`() {
        assertTrue(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_400))
        assertTrue(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_000 + PENDING_ENTRY_TTL_MS))
        assertFalse(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_001 + PENDING_ENTRY_TTL_MS))
        // Clock went backwards (shouldn't happen with elapsedRealtime): don't trust it.
        assertFalse(pendingEntryFresh(createdAtMs = 5_000, nowMs = 1_000))
    }
}
