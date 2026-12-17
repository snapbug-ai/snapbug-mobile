package io.snapbug.recorder.capture

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandoffGateTest {
    @Test
    fun importsAtStartIntoEmptySlot() {
        assertTrue(HandoffGate().mayImport(slotEmpty = true))
    }

    @Test
    fun neverImportsIntoOccupiedSlot() {
        val gate = HandoffGate()
        assertFalse(gate.mayImport(slotEmpty = false))
        assertFalse(gate.homeShown(slotEmpty = false))
    }

    @Test
    fun afterPublishPingsWaitForHome() {
        val gate = HandoffGate()
        gate.published()
        // App consumed the capture and opened it: slot empty, but a capture screen is open.
        assertFalse(gate.mayImport(slotEmpty = true))
        assertTrue(gate.homeShown(slotEmpty = true))
        assertTrue(gate.mayImport(slotEmpty = true))
    }

    @Test
    fun homeShownWhileCaptureWaitsDoesNotOpenTheGate() {
        val gate = HandoffGate()
        gate.published()
        gate.homeShown(slotEmpty = false)
        // The waiting capture is then consumed and opened; a ping must not replace it.
        assertFalse(gate.mayImport(slotEmpty = true))
    }

    @Test
    fun leavingHomeClosesTheGate() {
        val gate = HandoffGate()
        gate.homeShown(slotEmpty = true)
        gate.homeHidden()
        assertFalse(gate.mayImport(slotEmpty = true))
    }
}
