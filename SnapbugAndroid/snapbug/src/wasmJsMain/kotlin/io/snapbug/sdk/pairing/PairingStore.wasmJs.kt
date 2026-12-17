package io.snapbug.sdk.pairing

import io.snapbug.sdk.SnapbugContext
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.serialization.json.Json

private const val STORAGE_KEY = "snapbug.pairing"

/**
 * Browser-backed pairing slot. Persists the pairing in `localStorage` so a reload keeps it,
 * and seeds itself from the page URL: `?snapbug_relay=…&snapbug_room=…` is the web's deeplink,
 * since a browser cannot receive `snapbug://connect`.
 *
 * A pairing in the URL replaces the stored one, like scanning a fresh QR code. Storage access
 * is guarded: `localStorage` throws in a sandboxed iframe or with site data blocked, and that
 * must never take the host page down.
 */
internal class WebPairingStore(
    private val json: Json = Json { encodeDefaults = true },
) : PairingStore {

    override fun read(): String? {
        parseWebPairingQuery(runCatching { window.location.search }.getOrNull())?.let { fromUrl ->
            val serialized = json.encodeToString(PairingState.serializer(), fromUrl)
            write(serialized)
            return serialized
        }
        return runCatching { localStorage.getItem(STORAGE_KEY) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    override fun write(value: String?) {
        runCatching {
            if (value == null) localStorage.removeItem(STORAGE_KEY) else localStorage.setItem(STORAGE_KEY, value)
        }
    }
}

internal actual fun createPairingStore(context: SnapbugContext): PairingStore = WebPairingStore()

private const val LOBBY_ID_KEY = "snapbug.lobbyId"

internal actual fun createLobbyIdStore(context: SnapbugContext): PairingStore =
    object : PairingStore {
        override fun read(): String? = runCatching { localStorage.getItem(LOBBY_ID_KEY) }.getOrNull()

        override fun write(value: String?) {
            runCatching { if (value == null) localStorage.removeItem(LOBBY_ID_KEY) else localStorage.setItem(LOBBY_ID_KEY, value) }
        }
    }
