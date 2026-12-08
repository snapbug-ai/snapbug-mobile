package io.snapbug.recorder.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DesktopConnectionStateTest {

    @Test
    fun disconnectedIsSingletonObject() {
        val a: DesktopConnectionState = DesktopConnectionState.Disconnected
        val b: DesktopConnectionState = DesktopConnectionState.Disconnected
        assertTrue(a === b)
    }

    @Test
    fun connectingIsSingletonObject() {
        val a: DesktopConnectionState = DesktopConnectionState.Connecting
        val b: DesktopConnectionState = DesktopConnectionState.Connecting
        assertTrue(a === b)
    }

    @Test
    fun connectedDefaultsRelayAndWebRtcToFalse() {
        val state = DesktopConnectionState.Connected(desktopIp = "192.168.1.10")
        assertEquals("192.168.1.10", state.desktopIp)
        assertFalse(state.viaRelay)
        assertFalse(state.viaWebRtc)
    }

    @Test
    fun connectedRetainsExplicitFlags() {
        val state = DesktopConnectionState.Connected(
            desktopIp = "p2p",
            viaRelay = true,
            viaWebRtc = true,
        )
        assertTrue(state.viaRelay)
        assertTrue(state.viaWebRtc)
    }

    @Test
    fun connectedEqualityIsStructural() {
        val a = DesktopConnectionState.Connected("relay", viaRelay = true)
        val b = DesktopConnectionState.Connected("relay", viaRelay = true)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun connectedDiffersWhenIpDiffers() {
        assertNotEquals(
            DesktopConnectionState.Connected("direct"),
            DesktopConnectionState.Connected("relay"),
        )
    }

    @Test
    fun errorCarriesMessageAndUsesStructuralEquality() {
        val a = DesktopConnectionState.Error("boom")
        val b = DesktopConnectionState.Error("boom")
        assertEquals("boom", a.message)
        assertEquals(a, b)
        assertNotEquals(a, DesktopConnectionState.Error("other"))
    }

    @Test
    fun distinctStateTypesAreNotEqual() {
        val states: List<DesktopConnectionState> = listOf(
            DesktopConnectionState.Disconnected,
            DesktopConnectionState.Connecting,
            DesktopConnectionState.Connected("direct"),
            DesktopConnectionState.Error("e"),
        )
        for (i in states.indices) {
            for (j in states.indices) {
                if (i != j) assertNotEquals(states[i], states[j])
            }
        }
    }
}

/**
 * A rejected room code is the one error the room-code screen can explain in the user's
 * own words; every other SDK error only has the SDK's English text to show.
 */
class SdkConnectionStateMappingTest {

    @Test
    fun roomNotFoundIsCarriedIntoTheErrorState() {
        val mapped = io.snapbug.sdk.SnapbugConnectionState.Error(
            message = "Room not found",
            reason = io.snapbug.sdk.SnapbugConnectionError.RoomNotFound,
        ).toDesktopConnectionState()

        assertEquals(DesktopConnectionState.Error("Room not found", roomNotFound = true), mapped)
    }

    @Test
    fun anUnexplainedErrorKeepsItsMessageAndIsNotRoomNotFound() {
        val mapped = io.snapbug.sdk.SnapbugConnectionState.Error("Connection rejected")
            .toDesktopConnectionState()

        assertEquals(DesktopConnectionState.Error("Connection rejected"), mapped)
        assertFalse((mapped as DesktopConnectionState.Error).roomNotFound)
    }

    @Test
    fun aWebRtcConnectionIsReportedAsPeerToPeer() {
        val mapped = io.snapbug.sdk.SnapbugConnectionState.Connected(viaRelay = true, viaWebRtc = true)
            .toDesktopConnectionState()

        assertEquals(DesktopConnectionState.Connected("p2p", viaRelay = true, viaWebRtc = true), mapped)
    }
}

/**
 * A refused code is announced once and then buried by the SDK's own retry loop, so the
 * screen has to hold on to it until something actually changes for the user.
 */
class RoomNotFoundStickinessTest {

    @Test
    fun retrying_in_the_background_does_not_wipe_the_message() {
        assertEquals(
            DesktopConnectionState.Error(ROOM_NOT_FOUND_MESSAGE, roomNotFound = true),
            DesktopConnectionState.Connecting.keepingRoomNotFound(roomNotFound = true),
        )
        assertEquals(
            DesktopConnectionState.Error(ROOM_NOT_FOUND_MESSAGE, roomNotFound = true),
            DesktopConnectionState.Disconnected.keepingRoomNotFound(roomNotFound = true),
        )
    }

    @Test
    fun connecting_for_real_clears_the_message() {
        val connected = DesktopConnectionState.Connected("relay", viaRelay = true)
        assertEquals(connected, connected.keepingRoomNotFound(roomNotFound = true))
    }

    @Test
    fun without_a_refusal_the_state_passes_through_untouched() {
        assertEquals(
            DesktopConnectionState.Connecting,
            DesktopConnectionState.Connecting.keepingRoomNotFound(roomNotFound = false),
        )
    }
}
