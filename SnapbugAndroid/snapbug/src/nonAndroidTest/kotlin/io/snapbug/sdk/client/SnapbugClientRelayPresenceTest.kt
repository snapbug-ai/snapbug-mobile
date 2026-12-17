@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.client

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.pairing.PairingStore
import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The relay admits a mobile into a room with no desktop (an orphaned room after a desktop restart),
 * so an open relay WS doesn't mean "connected". The SDK learns about the desktop's presence from
 * relay control frames, which aren't addressed to plugins.
 */
class SnapbugClientRelayPresenceTest {

    @Test
    fun `an open relay socket alone does not mean the desktop is there`() = runTest {
        val ws = CapturingWebSocketClient()
        val client = relayClient(ws)
        client.connect(onClosed = {}, onMessageReceived = {})

        val present = assertNotNull(client.desktopPeerPresent, "relay-WS must report desktop presence")
        assertEquals(false, present.value)
    }

    @Test
    fun `relay control frames toggle presence and never reach the plugins`() = runTest {
        val ws = CapturingWebSocketClient()
        val client = relayClient(ws)
        val delivered = mutableListOf<String>()
        client.connect(onClosed = {}, onMessageReceived = { delivered += it })
        val present = client.desktopPeerPresent!!

        ws.receive("""{"_relay":"peerConnected","role":"desktop","webrtc":true}""")
        assertEquals(true, present.value)

        ws.receive("""{"_relay":"pong","ts":1}""")
        ws.receive("""{"_relay":"peerDisconnected","role":"desktop"}""")
        assertEquals(false, present.value)

        assertEquals(emptyList(), delivered)
    }

    @Test
    fun `a protocol message proves the desktop on a relay without control frames`() = runTest {
        val ws = CapturingWebSocketClient()
        val client = relayClient(ws)
        val delivered = mutableListOf<String>()
        client.connect(onClosed = {}, onMessageReceived = { delivered += it })

        val message = """{"plugin":"network","method":"setupMocks","body":[]}"""
        ws.receive(message)

        assertEquals(true, client.desktopPeerPresent!!.value)
        assertEquals(listOf(message), delivered)
    }

    @Test
    fun `a closed relay socket drops presence`() = runTest {
        val ws = CapturingWebSocketClient()
        val client = relayClient(ws)
        client.connect(onClosed = {}, onMessageReceived = {})
        ws.receive("""{"_relay":"peerConnected","role":"desktop"}""")

        ws.close()

        assertEquals(false, client.desktopPeerPresent!!.value)
    }

    @Test
    fun `a direct connection proves its peer itself`() = runTest {
        val client = SnapbugClient(
            context = SnapbugContext(),
            serverHost = "127.0.0.1",
            webSocketClient = CapturingWebSocketClient(),
            pairingStore = EmptyPairingStore(),
        )
        client.connect(onClosed = {}, onMessageReceived = {})

        assertNull(client.desktopPeerPresent)
    }

    @Test
    fun `relay control kind is read only from the top-level _relay field`() {
        assertEquals("peerConnected", relayControlKind("""{"_relay":"peerConnected","role":"desktop"}"""))
        assertNull(relayControlKind("""{"plugin":"logs","method":"x","body":"{\"_relay\":\"peerConnected\"}"}"""))
        assertNull(relayControlKind("not json \"_relay\""))
    }

    private fun relayClient(ws: SnapbugWebSocketClient) = SnapbugClient(
        context = SnapbugContext(),
        relayHost = "relay.snapbug.dev",
        roomCode = "052709",
        webSocketClient = ws,
        pairingStore = EmptyPairingStore(),
    )
}

private class EmptyPairingStore : PairingStore {
    override fun read(): String? = null
    override fun write(value: String?) = Unit
}

private class CapturingWebSocketClient : SnapbugWebSocketClient {
    private var onMessage: ((String) -> Unit)? = null
    private var onClosed: (() -> Unit)? = null

    fun receive(text: String) = onMessage!!.invoke(text)
    fun close() = onClosed!!.invoke()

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
        onMessage = onMessageReceived
        this.onClosed = onClosed
    }

    override suspend fun sendPendingMessages() = Unit
    override suspend fun sendMessage(message: String): Boolean = true
    override suspend fun sendBinaryMessage(data: ByteArray): Boolean = true
    override fun queuedBytes(): Long = 0L
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false
    override suspend fun disconnect() = Unit
}
