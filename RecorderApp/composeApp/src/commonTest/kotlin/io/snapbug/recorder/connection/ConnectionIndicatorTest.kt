package io.snapbug.recorder.connection

import io.snapbug.recorder.designsystem.StatusTone
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectionIndicatorTest {

    @Test
    fun nullMapsToOffline() {
        assertEquals(ConnectionIndicator.OFFLINE, (null as DesktopConnectionState?).toConnectionIndicator())
    }

    @Test
    fun disconnectedMapsToOffline() {
        assertEquals(
            ConnectionIndicator.OFFLINE,
            DesktopConnectionState.Disconnected.toConnectionIndicator(),
        )
    }

    @Test
    fun connectingMapsToConnecting() {
        assertEquals(
            ConnectionIndicator.CONNECTING,
            DesktopConnectionState.Connecting.toConnectionIndicator(),
        )
    }

    @Test
    fun connectedViaWebRtcMapsToP2p() {
        assertEquals(
            ConnectionIndicator.CONNECTED_P2P,
            DesktopConnectionState.Connected(desktopIp = "p2p", viaWebRtc = true).toConnectionIndicator(),
        )
    }

    @Test
    fun connectedViaRelayMapsToRelay() {
        assertEquals(
            ConnectionIndicator.CONNECTED_RELAY,
            DesktopConnectionState.Connected(desktopIp = "relay", viaRelay = true).toConnectionIndicator(),
        )
    }

    @Test
    fun connectedDirectMapsToRelayBucket() {
        // No WebRTC → treated as a relay/non-p2p connection for badge purposes
        assertEquals(
            ConnectionIndicator.CONNECTED_RELAY,
            DesktopConnectionState.Connected(desktopIp = "direct").toConnectionIndicator(),
        )
    }

    @Test
    fun errorMapsToError() {
        assertEquals(
            ConnectionIndicator.ERROR,
            DesktopConnectionState.Error("boom").toConnectionIndicator(),
        )
    }

    @Test
    fun toneMapsEveryIndicator() {
        assertEquals(StatusTone.Ok, ConnectionIndicator.CONNECTED_P2P.tone())
        assertEquals(StatusTone.Ok, ConnectionIndicator.CONNECTED_RELAY.tone())
        assertEquals(StatusTone.Wait, ConnectionIndicator.CONNECTING.tone())
        assertEquals(StatusTone.Neutral, ConnectionIndicator.OFFLINE.tone())
        assertEquals(StatusTone.Error, ConnectionIndicator.ERROR.tone())
    }
}
