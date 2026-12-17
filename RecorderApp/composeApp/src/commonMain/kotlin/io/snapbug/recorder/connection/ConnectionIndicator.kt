package io.snapbug.recorder.connection

import io.snapbug.recorder.designsystem.StatusTone

/**
 * Visual buckets for the desktop connection indicator shown in the UI.
 *
 * Collapses [DesktopConnectionState] into the distinct states that get their
 * own colour and label on the HomeScreen badge. `null` (no connection wired)
 * and [DesktopConnectionState.Disconnected] both read as [OFFLINE] — from the
 * user's perspective "the desktop is asleep".
 */
enum class ConnectionIndicator {
    CONNECTED_P2P,
    CONNECTED_RELAY,
    CONNECTING,
    OFFLINE,
    ERROR,
}

fun DesktopConnectionState?.toConnectionIndicator(): ConnectionIndicator = when (this) {
    is DesktopConnectionState.Connected ->
        if (viaWebRtc) ConnectionIndicator.CONNECTED_P2P else ConnectionIndicator.CONNECTED_RELAY
    DesktopConnectionState.Connecting -> ConnectionIndicator.CONNECTING
    is DesktopConnectionState.Error -> ConnectionIndicator.ERROR
    DesktopConnectionState.Disconnected, null -> ConnectionIndicator.OFFLINE
}

fun ConnectionIndicator.tone(): StatusTone = when (this) {
    ConnectionIndicator.CONNECTED_P2P, ConnectionIndicator.CONNECTED_RELAY -> StatusTone.Ok
    ConnectionIndicator.CONNECTING -> StatusTone.Wait
    ConnectionIndicator.OFFLINE -> StatusTone.Neutral
    ConnectionIndicator.ERROR -> StatusTone.Error
}
