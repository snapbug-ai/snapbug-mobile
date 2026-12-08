package io.snapbug.sdk.debugfeedback.qr

data class ConnectionInfo(
    val host: String? = null,
    val wsPort: Int = 9023,
    val httpPort: Int = 9024,
    val relayHost: String? = null,
    val roomCode: String? = null,
    val environment: PairingEnvironment? = null,
)

/**
 * Parses `snapbug://connect?host=X&ws=Y&http=Z&env=E&relay=R&room=C` URL into [ConnectionInfo].
 * Returns `null` if the URL is not a valid Snapbug connection URL.
 *
 * Supports:
 * - Local only: `snapbug://connect?host=192.168.1.5`
 * - Relay only: `snapbug://connect?relay=license.snapbug.ai&room=123456`
 * - Relay with explicit environment: `snapbug://connect?env=dev&relay=license-dev.snapbug.ai&room=123456`
 * - Both (fallback): `snapbug://connect?host=192.168.1.5&ws=9023&http=9024&relay=license.snapbug.ai&room=123456`
 */
fun parseConnectionUrl(url: String): ConnectionInfo? {
    val target = url.substringBefore('?')
    if (target != "snapbug://connect") return null
    val queryStart = url.indexOf('?')
    if (queryStart < 0) return null

    val params = url.substring(queryStart + 1)
        .split('&')
        .mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0) part.substring(0, eq) to part.substring(eq + 1) else null
        }
        .toMap()

    val host = params["host"]?.takeIf { it.isNotBlank() }
    val wsPort = params["ws"]?.toIntOrNull() ?: 9023
    val httpPort = params["http"]?.toIntOrNull() ?: 9024
    val relayHost = params["relay"]?.takeIf { it.isNotBlank() }
    val roomCode = params["room"]?.takeIf { it.isNotBlank() }
    val environment = PairingEnvironment.fromQueryValue(params["env"])
        ?: PairingEnvironment.fromRelayHost(relayHost)

    // Must have at least local host or relay+room
    if (host == null && (relayHost == null || roomCode == null)) return null

    return ConnectionInfo(
        host = host,
        wsPort = wsPort,
        httpPort = httpPort,
        relayHost = relayHost,
        roomCode = roomCode,
        environment = environment,
    )
}
