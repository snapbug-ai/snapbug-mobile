package io.snapbug.sdk.debugfeedback.overlay

import io.snapbug.sdk.SnapbugConnectionState
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectionDotTest {

    @Test
    fun nullMapsToOffline() {
        assertEquals(ConnectionDot.OFFLINE, (null as SnapbugConnectionState?).toConnectionDot())
    }

    @Test
    fun disconnectedMapsToOffline() {
        assertEquals(ConnectionDot.OFFLINE, SnapbugConnectionState.Disconnected.toConnectionDot())
    }

    @Test
    fun connectingMapsToConnecting() {
        assertEquals(ConnectionDot.CONNECTING, SnapbugConnectionState.Connecting.toConnectionDot())
    }

    @Test
    fun connectedMapsToConnected() {
        assertEquals(
            ConnectionDot.CONNECTED,
            SnapbugConnectionState.Connected(viaRelay = true).toConnectionDot(),
        )
        assertEquals(
            ConnectionDot.CONNECTED,
            SnapbugConnectionState.Connected(viaRelay = false, viaWebRtc = true).toConnectionDot(),
        )
    }

    @Test
    fun errorMapsToError() {
        assertEquals(ConnectionDot.ERROR, SnapbugConnectionState.Error("boom").toConnectionDot())
    }
}
