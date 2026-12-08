package io.snapbug.sdk.transport.webrtc

import com.shepeliev.webrtckmp.IceServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TurnCredentialsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `decodes and maps cloudflare ice servers`() {
        val body = """
            {"iceServers":[
              {"urls":["stun:stun.cloudflare.com:3478"]},
              {"urls":["turn:turn.cloudflare.com:3478?transport=udp"],"username":"u","credential":"c"}
            ]}
        """.trimIndent()
        val parsed = json.decodeFromString(TurnIceServersResponse.serializer(), body)
        val ice = parsed.toIceServers()
        assertEquals(2, ice.size)
        assertEquals("u", ice[1].username)
        assertEquals("c", ice[1].password)
        assertTrue(ice[1].urls.first().startsWith("turn:"))
    }

    @Test
    fun `empty response maps to empty list`() {
        val parsed = TurnIceServersResponse(iceServers = emptyList())
        assertEquals(0, parsed.toIceServers().size)
    }

    @Test
    fun `a stalled TURN lookup gives up and connects with STUN only`() = runTest {
        val servers = withTurnFetchTimeout(timeoutMs = 4_000) {
            // A relay that accepts the socket and never answers: without a cap this is the
            // whole connect attempt, paid again for every relay host tried.
            delay(60_000)
            listOf(IceServer(urls = listOf("turn:example:3478")))
        }

        assertEquals(emptyList(), servers)
    }

    @Test
    fun `a TURN lookup that answers in time is used`() = runTest {
        val servers = withTurnFetchTimeout(timeoutMs = 4_000) {
            delay(100)
            listOf(IceServer(urls = listOf("turn:example:3478")))
        }

        assertEquals(1, servers.size)
    }
}
