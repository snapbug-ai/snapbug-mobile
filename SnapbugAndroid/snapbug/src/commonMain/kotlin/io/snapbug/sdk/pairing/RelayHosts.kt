package io.snapbug.sdk.pairing

/**
 * Relay hosts a manually typed room code can belong to.
 *
 * A six-digit code says nothing about which relay minted it, and picking the wrong one
 * fails exactly like a wrong code would: the relay accepts the socket and closes it with
 * 1008 "Room not found or full". Asking the user to also pick Prod/Dev only moved that
 * failure onto them — silently, because the SDK never surfaced the rejection. Instead the
 * SDK walks these hosts for the same code (see `SnapbugClient.advanceRelayHostCandidate`).
 *
 * Order matters: production first, so the overwhelmingly common case connects on the first
 * attempt and only in-house devices pay the extra round trip.
 */
internal object RelayHosts {
    const val PROD: String = "license.snapbug.ai"
    const val DEV: String = "license-dev.snapbug.ai"

    /** Hosts tried, in order, for a room code that arrived without one. */
    val DEFAULT_CANDIDATES: List<String> = listOf(PROD, DEV)
}
