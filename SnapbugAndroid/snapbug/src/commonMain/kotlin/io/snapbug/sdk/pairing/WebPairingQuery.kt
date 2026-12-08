package io.snapbug.sdk.pairing

/**
 * Pairing carried in a page's own URL query — the web's equivalent of the
 * `snapbug://connect?relay=…&room=…` deeplink.
 *
 * A browser cannot receive the custom-scheme deeplink and the web SDK draws no
 * UI of its own, so before this the only host a wasm build could ever reach was
 * the hardcoded `localhost:9023` — a port nothing has listened on since relay
 * became the sole transport. That left web reports with no way to reach the
 * inspector at all.
 *
 * Parameters are prefixed because they are read off the *host application's*
 * URL, where bare `relay`/`room` could easily belong to the app itself.
 */
internal const val WEB_PAIRING_RELAY_PARAM = "snapbug_relay"
internal const val WEB_PAIRING_ROOM_PARAM = "snapbug_room"

/**
 * Extracts a complete pairing from a `location.search`-style string (leading `?`
 * optional). Returns `null` unless BOTH halves are present — a partial pairing
 * can never reach the relay, and silently keeping half of one would strand the
 * SDK on a dead path while looking configured.
 */
internal fun parseWebPairingQuery(search: String?): PairingState? {
    if (search.isNullOrBlank()) return null

    val params = search.removePrefix("?")
        .split('&')
        .mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0) part.substring(0, eq) to percentDecode(part.substring(eq + 1)) else null
        }
        .toMap()

    val relayHost = params[WEB_PAIRING_RELAY_PARAM]?.takeIf { it.isNotBlank() } ?: return null
    val roomCode = params[WEB_PAIRING_ROOM_PARAM]?.takeIf { it.isNotBlank() } ?: return null
    return PairingState(relayHost = relayHost, roomCode = roomCode)
}

/**
 * Minimal `application/x-www-form-urlencoded` decoding. Relay hosts arrive
 * percent-encoded whenever they carry a port (`localhost%3A8090`), which is the
 * normal shape for a local daemon. Malformed escapes are left verbatim rather
 * than throwing: a bad character in a query must not take the SDK down.
 */
private fun percentDecode(value: String): String {
    if (!value.contains('%') && !value.contains('+')) return value
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        when {
            c == '+' -> { out.append(' '); i++ }
            c == '%' && i + 2 < value.length -> {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex == null) { out.append(c); i++ } else { out.append(hex.toChar()); i += 3 }
            }
            else -> { out.append(c); i++ }
        }
    }
    return out.toString()
}
