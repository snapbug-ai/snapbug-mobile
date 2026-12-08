@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.client

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.pairing.PairingSource
import io.snapbug.sdk.pairing.PairingState
import io.snapbug.sdk.pairing.PairingStore
import io.snapbug.sdk.pairing.RelayHosts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A six-digit room code alone does not say which relay minted it, and picking the wrong
 * one fails identically to a wrong code: the relay closes with 1008 "Room not found".
 * The SDK therefore walks the known relay hosts for the same code instead of asking the
 * user to guess the environment.
 */
class SnapbugClientRelayCandidatesTest {

    @Test
    fun `a bare room code targets the prod relay first`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        val client = createClient(webSocketClient)

        client.updateRelay(relayHost = null, roomCode = "306049")
        client.connect(onClosed = {}, onMessageReceived = {})

        assertEquals(
            listOf("wss://${RelayHosts.PROD}/relay/306049?role=mobile"),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `advancing after a rejection retries the same code on the dev relay`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        val client = createClient(webSocketClient)
        client.updateRelay(relayHost = null, roomCode = "306049")
        client.connect(onClosed = {}, onMessageReceived = {})

        assertTrue(client.advanceRelayHostCandidate(), "prod was rejected, dev is still untried")
        client.connect(onClosed = {}, onMessageReceived = {})

        assertEquals(
            listOf(
                "wss://${RelayHosts.PROD}/relay/306049?role=mobile",
                "wss://${RelayHosts.DEV}/relay/306049?role=mobile",
            ),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `exhausting the candidates reports no progress and starts the next round at prod`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        val client = createClient(webSocketClient)
        client.updateRelay(relayHost = null, roomCode = "306049")

        assertTrue(client.advanceRelayHostCandidate())
        // Every host has now been tried once: the caller must fall back to its backoff
        // instead of hammering the relay in a tight loop.
        assertFalse(client.advanceRelayHostCandidate())

        client.connect(onClosed = {}, onMessageReceived = {})
        assertEquals(
            listOf("wss://${RelayHosts.PROD}/relay/306049?role=mobile"),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `an explicitly paired relay host is never swapped out`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        val client = createClient(webSocketClient)

        // QR pairing carries the host, so the code is known to belong to it.
        client.updateRelay(relayHost = "relay.snapbug.dev:443", roomCode = "room-123")

        assertFalse(client.advanceRelayHostCandidate())
        client.connect(onClosed = {}, onMessageReceived = {})
        assertEquals(
            listOf("wss://relay.snapbug.dev:443/relay/room-123?role=mobile"),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `the host that is being tried is the one persisted for the next app start`() = runTest {
        val store = FakePairingStore()
        val client = createClient(UrlRecordingWebSocketClient(), store)

        client.updateRelay(relayHost = null, roomCode = "306049")
        assertTrue(store.value?.contains(RelayHosts.PROD) == true, "got ${store.value}")

        client.advanceRelayHostCandidate()

        assertTrue(store.value?.contains(RelayHosts.DEV) == true, "got ${store.value}")
    }

    @Test
    fun `a room code configured at startup gets the same host search`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        // RecorderApp starts the SDK with the code the user just typed, before any
        // updateRelay call exists to walk the hosts.
        val client = SnapbugClient(
            context = SnapbugContext(),
            roomCode = "306049",
            webSocketClient = webSocketClient,
            pairingStore = FakePairingStore(),
        )

        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.advanceRelayHostCandidate())
        client.connect(onClosed = {}, onMessageReceived = {})

        assertEquals(
            listOf(
                "wss://${RelayHosts.PROD}/relay/306049?role=mobile",
                "wss://${RelayHosts.DEV}/relay/306049?role=mobile",
            ),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `a settled relay host survives a later disconnect`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        val client = createClient(webSocketClient)
        client.updateRelay(relayHost = null, roomCode = "306049")
        client.advanceRelayHostCandidate()

        // The room answered on this host: a disconnect hours later must reconnect here,
        // not resume guessing from the top.
        client.pinRelayHostCandidate()

        assertFalse(client.advanceRelayHostCandidate())
        client.connect(onClosed = {}, onMessageReceived = {})
        assertEquals(
            listOf("wss://${RelayHosts.DEV}/relay/306049?role=mobile"),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `unpairing still clears the persisted pairing`() = runTest {
        val store = FakePairingStore()
        val client = createClient(UrlRecordingWebSocketClient(), store)
        client.updateRelay(relayHost = null, roomCode = "306049")

        client.updateRelay(relayHost = null, roomCode = null)

        assertEquals(null, store.value)
        assertFalse(client.advanceRelayHostCandidate())
    }

    @Test
    fun `the pairing source survives a restart and a relay host walk`() = runTest {
        val store = FakePairingStore()
        val client = createClient(UrlRecordingWebSocketClient(), store)
        client.updateRelay(relayHost = null, roomCode = "306049", relayToken = null, source = PairingSource.LOBBY)
        client.advanceRelayHostCandidate() // re-saves the host being tried — must keep the source

        val restarted = createClient(UrlRecordingWebSocketClient(), store)
        assertEquals(PairingState(RelayHosts.DEV, "306049", PairingSource.LOBBY), restarted.currentPairing())

        // The public path is always manual.
        restarted.updateRelay(relayHost = "relay.example", roomCode = "111111")
        assertEquals(PairingSource.MANUAL, createClient(UrlRecordingWebSocketClient(), store).currentPairing()?.source)
    }

    @Test
    fun `with the organization's own relay a typed code goes only there`() = runTest {
        val webSocketClient = UrlRecordingWebSocketClient()
        // Self-hosted: the phone must never reach out to license.snapbug.ai.
        val client = SnapbugClient(
            context = SnapbugContext(),
            webSocketClient = webSocketClient,
            pairingStore = FakePairingStore(),
            ownRelayHost = " snapbug.corp.example:8443 ",
        )

        client.updateRelay(relayHost = null, roomCode = "306049")
        client.connect(onClosed = {}, onMessageReceived = {})

        assertFalse(client.advanceRelayHostCandidate(), "no public relay to fall back to")
        assertEquals(listOf("snapbug.corp.example:8443"), client.codeRelayHosts)
        assertEquals(
            listOf("wss://snapbug.corp.example:8443/relay/306049?role=mobile"),
            webSocketClient.connectUrls,
        )
    }

    @Test
    fun `a blank own relay means the public relays`() {
        val client = SnapbugClient(context = SnapbugContext(), pairingStore = FakePairingStore(), ownRelayHost = "  ")
        assertEquals(RelayHosts.DEFAULT_CANDIDATES, client.codeRelayHosts)
    }

    @Test
    fun `a pairing persisted before the lobby existed counts as manual`() = runTest {
        val store = FakePairingStore(value = """{"relayHost":"license.snapbug.ai","roomCode":"123456"}""")
        assertEquals(PairingSource.MANUAL, createClient(UrlRecordingWebSocketClient(), store).currentPairing()?.source)
    }
}

private class FakePairingStore(var value: String? = null) : PairingStore {
    override fun read(): String? = value
    override fun write(value: String?) { this.value = value }
}

private class UrlRecordingWebSocketClient : io.snapbug.sdk.websocket.SnapbugWebSocketClient {
    val connectUrls = mutableListOf<String>()

    override suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) = Unit

    override suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        // The installation the SDK names to the relay (SNA-197) is covered by RelayUrlTest.
        connectUrls += url.replace(Regex("&(device|app|name)=[^&]*"), "")
    }

    override suspend fun sendPendingMessages() = Unit

    override suspend fun sendMessage(message: String): Boolean = true

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean = true

    override fun queuedBytes(): Long = 0L

    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false

    override suspend fun disconnect() = Unit
}

private fun createClient(
    webSocketClient: io.snapbug.sdk.websocket.SnapbugWebSocketClient,
    pairingStore: PairingStore = FakePairingStore(),
): SnapbugClient = SnapbugClient(
    context = SnapbugContext(),
    webSocketClient = webSocketClient,
    pairingStore = pairingStore,
)
