package io.snapbug.sdk.transport.webrtc

import com.shepeliev.webrtckmp.IceServer
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class TurnIceServerDto(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

@Serializable
data class TurnIceServersResponse(val iceServers: List<TurnIceServerDto>)

/** Maps the server response into webrtc-kmp [IceServer]s. */
fun TurnIceServersResponse.toIceServers(): List<IceServer> =
    iceServers.map { dto ->
        IceServer(
            urls = dto.urls,
            username = dto.username ?: "",
            password = dto.credential ?: "",
        )
    }

/**
 * Fetches TURN ICE servers from the relay server. Returns an empty list on any failure
 * (caller falls back to STUN-only). [relayHost] may include a port; scheme is http for
 * localhost, https otherwise, like the signaling ws/wss rule.
 *
 * The server accepts either [token] (Bearer) or [roomCode] (`?code=`); devices pair by code
 * and usually hold no token. Both are optional: without either it degrades to STUN-only.
 */
internal suspend fun fetchTurnIceServers(
    httpClient: HttpClient,
    relayHost: String,
    roomCode: String? = null,
    token: String? = null,
    json: Json = Json { ignoreUnknownKeys = true },
    timeoutMs: Long = TURN_FETCH_TIMEOUT_MS,
): List<IceServer> = withTurnFetchTimeout(timeoutMs) {
    fetchTurnIceServersUncapped(httpClient, relayHost, roomCode, token, json)
}

/**
 * Caps the optional TURN lookup. The client has no timeouts of its own, so a slow relay would
 * otherwise stall the whole connect, once per relay host tried. STUN-only is a worse
 * connection, never a missing one.
 */
internal suspend fun withTurnFetchTimeout(
    timeoutMs: Long,
    fetch: suspend () -> List<IceServer>,
): List<IceServer> = withTimeoutOrNull(timeoutMs) { fetch() }
    ?: run {
        WebRtcLog.w("TurnCredentials", "TURN credentials timed out after ${timeoutMs}ms, using STUN only")
        emptyList()
    }

/** Milliseconds the optional TURN lookup may hold up a connection attempt. */
internal const val TURN_FETCH_TIMEOUT_MS: Long = 4_000

private suspend fun fetchTurnIceServersUncapped(
    httpClient: HttpClient,
    relayHost: String,
    roomCode: String?,
    token: String?,
    json: Json,
): List<IceServer> = try {
    val host = relayHost.substringBefore(":")
    val scheme = if (host == "localhost" || host.startsWith("127.") || host == "0.0.0.0") "http" else "https"
    val query = roomCode?.takeIf { it.isNotBlank() }?.let { "?code=$it" }.orEmpty()
    val response = httpClient.get("$scheme://$relayHost/api/turn/credentials$query") {
        if (!token.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $token")
    }
    if (response.status.isSuccess() && response.status.value != 204) {
        json.decodeFromString(TurnIceServersResponse.serializer(), response.bodyAsText()).toIceServers()
    } else {
        // Not fatal (STUN remains), but it decides whether a device behind symmetric NAT
        // connects, so log the status.
        WebRtcLog.w("TurnCredentials", "TURN credentials refused: ${response.status}")
        emptyList()
    }
} catch (e: Throwable) {
    WebRtcLog.w("TurnCredentials", "Failed to fetch TURN credentials: ${e.message}")
    emptyList()
}
