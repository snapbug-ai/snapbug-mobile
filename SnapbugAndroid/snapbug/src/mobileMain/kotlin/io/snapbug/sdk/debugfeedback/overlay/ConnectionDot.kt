package io.snapbug.sdk.debugfeedback.overlay

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState

/**
 * Status of the connection dot drawn on the floating bubble.
 *
 * Collapses [SnapbugConnectionState] into the four visual buckets the bubble
 * dot distinguishes. A `null` SDK state (Snapbug not initialised) reads as
 * [OFFLINE].
 */
enum class ConnectionDot {
    CONNECTED,
    CONNECTING,
    OFFLINE,
    ERROR,
}

fun SnapbugConnectionState?.toConnectionDot(): ConnectionDot = when (this) {
    is SnapbugConnectionState.Connected -> ConnectionDot.CONNECTED
    is SnapbugConnectionState.Connecting -> ConnectionDot.CONNECTING
    is SnapbugConnectionState.Error -> ConnectionDot.ERROR
    SnapbugConnectionState.Disconnected, null -> ConnectionDot.OFFLINE
}

/**
 * Whether the SDK currently has a live link to the desktop inspector. Null-safe: the overlay
 * may be built before `Snapbug.start()` was called.
 */
internal fun isConnectedToDesktop(): Boolean =
    runCatching { Snapbug.instance?.connectionState?.value }.getOrNull()
        .toConnectionDot() == ConnectionDot.CONNECTED
