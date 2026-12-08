package io.snapbug.sdk

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a closed connection means depends on whether anything ever arrived on it — the
 * relay refuses an unknown room code by closing the socket, which from here looks like
 * a connection that never said a word.
 */
class ConnectionCloseOutcomeTest {

    @Test
    fun `an unanswered code is reported as room not found however long the attempt took`() {
        // The WebRTC path needs several seconds to notice the relay hung up, so the
        // quick-close window is no test of whether the code was refused.
        assertEquals(
            SnapbugConnectionState.Error("Room not found", SnapbugConnectionError.RoomNotFound),
            connectionStateAfterClose(receivedMessage = false, elapsedMs = 9_000, roomNotFoundArmed = true),
        )
    }

    @Test
    fun `a second refusal of the same code is not reported as room not found again`() {
        assertEquals(
            SnapbugConnectionState.Error("Connection rejected"),
            connectionStateAfterClose(receivedMessage = false, elapsedMs = 100, roomNotFoundArmed = false),
        )
    }

    @Test
    fun `a session that carried traffic just ends`() {
        assertEquals(
            SnapbugConnectionState.Disconnected,
            connectionStateAfterClose(receivedMessage = true, elapsedMs = 100, roomNotFoundArmed = true),
        )
    }

    @Test
    fun `a long silent session that is not a fresh pairing just ends`() {
        assertEquals(
            SnapbugConnectionState.Disconnected,
            connectionStateAfterClose(receivedMessage = false, elapsedMs = 60_000, roomNotFoundArmed = false),
        )
    }

    @Test
    fun `a close with nothing received backs off however long the attempt took`() {
        // Hammering a room that is merely full evicts whoever holds its single mobile slot.
        assertEquals(true, shouldBackOffAfterClose(receivedMessage = false))
    }

    @Test
    fun `a session that carried messages and dropped retries at once`() {
        assertEquals(false, shouldBackOffAfterClose(receivedMessage = true))
    }
}
