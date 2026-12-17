package io.snapbug.recorder.connection

import io.snapbug.sdk.SnapbugConnectionError
import io.snapbug.sdk.SnapbugConnectionState

sealed interface DesktopConnectionState {
    data object Disconnected : DesktopConnectionState
    data object Connecting : DesktopConnectionState
    data class Connected(val desktopIp: String, val viaRelay: Boolean = false, val viaWebRtc: Boolean = false) : DesktopConnectionState

    /**
     * [roomNotFound] marks the one failure the UI can phrase itself: no relay knows the
     * code. Everything else can only echo [message], which the SDK writes in English.
     */
    data class Error(val message: String, val roomNotFound: Boolean = false) : DesktopConnectionState
}

/** What the SDK calls a refused room code; the screen shows its own localized wording. */
internal const val ROOM_NOT_FOUND_MESSAGE = "Room not found"

/**
 * Keeps a refused code on screen while the SDK's retry loop flickers through Connecting and
 * Disconnected — the news arrives as a one-off event, and without this it would be gone
 * before the user could read it. Only an established connection clears it; entering another
 * code does too, by way of [io.snapbug.recorder.connection.RecorderSdkConnection.connectWithInfo].
 */
internal fun DesktopConnectionState.keepingRoomNotFound(roomNotFound: Boolean): DesktopConnectionState =
    if (roomNotFound && this !is DesktopConnectionState.Connected) {
        DesktopConnectionState.Error(ROOM_NOT_FOUND_MESSAGE, roomNotFound = true)
    } else {
        this
    }

/**
 * Before the user entered any code the SDK retries a default endpoint and reports transport
 * errors nobody asked about; those read as a neutral "not connected", never as a failure.
 */
internal fun DesktopConnectionState.hidingUnattemptedError(attempted: Boolean): DesktopConnectionState =
    if (!attempted && this is DesktopConnectionState.Error) DesktopConnectionState.Disconnected else this

internal fun SnapbugConnectionState.toDesktopConnectionState(): DesktopConnectionState = when (this) {
    is SnapbugConnectionState.Connected -> DesktopConnectionState.Connected(
        desktopIp = when {
            viaWebRtc -> "p2p"
            viaRelay -> "relay"
            else -> "direct"
        },
        viaRelay = viaRelay,
        viaWebRtc = viaWebRtc,
    )
    is SnapbugConnectionState.Connecting -> DesktopConnectionState.Connecting
    is SnapbugConnectionState.Disconnected -> DesktopConnectionState.Disconnected
    is SnapbugConnectionState.Error -> DesktopConnectionState.Error(
        message = message,
        roomNotFound = reason == SnapbugConnectionError.RoomNotFound,
    )
}
