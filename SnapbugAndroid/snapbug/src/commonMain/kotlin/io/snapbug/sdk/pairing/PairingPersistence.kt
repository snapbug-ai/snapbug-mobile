package io.snapbug.sdk.pairing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persisted relay pairing. Both fields are required to be useful: [connect]
 * only takes the relay path when relayHost AND roomCode are present, so a
 * partial state is treated as no state.
 */
@Serializable
internal data class PairingState(
    val relayHost: String? = null,
    val roomCode: String? = null,
    /** Who made the pairing; absent in JSON written before the lobby = [PairingSource.MANUAL]. */
    val source: PairingSource = PairingSource.MANUAL,
)

/**
 * Where a pairing came from. A manual one (QR, typed code, deeplink, public
 * `Snapbug.updateRelay`) outranks the project-key lobby: the lobby only drives a phone that has
 * no manual pairing (see `LobbyPairingSync`).
 */
@Serializable
internal enum class PairingSource {
    @SerialName("manual") MANUAL,
    @SerialName("lobby") LOBBY,
}

/**
 * Durable relay pairing across process restarts. Without this, relayHost /
 * roomCode live only in memory, so any app restart (or a crash-induced service
 * restart) drops the pairing and the SDK falls back to the dead localhost path
 * until the user re-scans the QR code.
 *
 * The roomCode is stable for the lifetime of the daemon's process (the daemon
 * rejoins a still-live relay room), so persisting it lets the phone reconnect
 * automatically while the daemon keeps running. If the daemon has since
 * restarted, its room changed and the persisted code points at a dead room —
 * the relay connect simply fails (no crash) and the user re-pairs.
 */
internal class PairingPersistence(
    private val store: PairingStore,
    // coerceInputValues: a source written by a future SDK falls back to MANUAL, not to "no pairing".
    private val json: Json = Json { ignoreUnknownKeys = true; coerceInputValues = true },
) {
    /** Returns the persisted pairing, or `null` when absent, partial or corrupt. */
    fun load(): PairingState? {
        val raw = store.read()?.takeIf { it.isNotBlank() } ?: return null
        val state = runCatching { json.decodeFromString(PairingState.serializer(), raw) }.getOrNull()
            ?: return null
        // Both halves are mandatory; a partial pairing can never reach the relay.
        return if (state.relayHost != null && state.roomCode != null) state else null
    }

    /** Persists a complete pairing; a missing half clears the slot instead. */
    fun save(relayHost: String?, roomCode: String?, source: PairingSource = PairingSource.MANUAL) {
        if (relayHost == null || roomCode == null) {
            store.write(null)
            return
        }
        store.write(json.encodeToString(PairingState.serializer(), PairingState(relayHost, roomCode, source)))
    }
}
