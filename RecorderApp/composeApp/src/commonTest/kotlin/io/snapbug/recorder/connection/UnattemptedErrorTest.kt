package io.snapbug.recorder.connection

import kotlin.test.Test
import kotlin.test.assertEquals

class UnattemptedErrorTest {

    @Test
    fun errorBeforeAnyAttemptIsNeutral() {
        val state = DesktopConnectionState.Error("Failed to connect to localhost/127.0.0.1:9023")
            .hidingUnattemptedError(attempted = false)
        assertEquals(DesktopConnectionState.Disconnected, state)
        assertEquals(ConnectionIndicator.OFFLINE, state.toConnectionIndicator())
    }

    @Test
    fun errorAfterAttemptStays() {
        val error = DesktopConnectionState.Error("boom")
        assertEquals(error, error.hidingUnattemptedError(attempted = true))
    }

    @Test
    fun otherStatesPassThrough() {
        val connecting = DesktopConnectionState.Connecting
        assertEquals(connecting, connecting.hidingUnattemptedError(attempted = false))
    }
}
