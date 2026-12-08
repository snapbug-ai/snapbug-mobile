package io.snapbug.sdk.client

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.utils.currentTimeMillis
import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SNA-181: a phone that fell back to the relay WS moves back onto WebRTC by itself. */
class SnapbugClientWebRtcUpgradeTest {

    @Test
    fun `relay fallback moves to WebRTC after one pause without reporting a close`() = runTest {
        val transport = UpgradeFakeTransport(results = ArrayDeque(listOf(false, true)))
        val ws = DisplaceableWebSocket()
        val client = client(transport, ws)
        var closes = 0

        client.connect(onClosed = { closes++ }, onMessageReceived = {})
        assertFalse(client.viaWebRtc)
        ws.deliver(PEER_CONNECTED)

        realWait { client.viaWebRtc }

        assertEquals(2, transport.connectTimes.size)
        assertEquals(1, ws.connectUrls.size, "the relay WS is not rebuilt after a successful handover")
        assertFalse(ws.connected, "the relay WS goes once the DataChannel is open")
        assertEquals(0, closes, "the retired relay WS closes silently")
        client.disconnect()
    }

    @Test
    fun `unavailable WebRTC keeps the relay alive and pauses grow`() = runTest {
        val transport = UpgradeFakeTransport(results = ArrayDeque())
        val ws = DisplaceableWebSocket()
        val client = client(transport, ws)
        var closes = 0

        client.connect(onClosed = { closes++ }, onMessageReceived = {})
        ws.deliver(PEER_CONNECTED)

        realWait { transport.connectTimes.size >= 4 }
        val closesBeforeTeardown = closes
        client.disconnect()

        val t = transport.connectTimes
        assertTrue(t[2] - t[1] >= 2 * PAUSE, "second pause doubles: ${t.zipWithNext { a, b -> b - a }}")
        assertTrue(t[3] - t[2] >= 4 * PAUSE, "third pause doubles again: ${t.zipWithNext { a, b -> b - a }}")
        assertEquals(0, closesBeforeTeardown)
        assertFalse(client.viaWebRtc)
        assertTrue(client.viaRelay)
        assertTrue(ws.connectUrls.size >= 4, "every failed handover rebuilds the relay WS")
        assertTrue(ws.pendingFlushes >= 3, "messages queued during the handover are flushed")
    }

    @Test
    fun `no retry while backgrounded or when the desktop has no WebRTC`() = runTest {
        val backgrounded = UpgradeFakeTransport(results = ArrayDeque())
        val bgWs = DisplaceableWebSocket()
        val bgClient = client(backgrounded, bgWs)
        bgClient.appInForeground = false
        bgClient.connect(onClosed = {}, onMessageReceived = {})
        bgWs.deliver(PEER_CONNECTED)

        val noRtc = UpgradeFakeTransport(results = ArrayDeque())
        val noRtcWs = DisplaceableWebSocket()
        val noRtcClient = client(noRtc, noRtcWs)
        noRtcClient.connect(onClosed = {}, onMessageReceived = {})
        noRtcWs.deliver("""{"_relay":"peerConnected","webrtc":false}""")

        withContext(Dispatchers.Default) { delay(PAUSE * 6) }
        bgClient.disconnect()
        noRtcClient.disconnect()

        assertEquals(1, backgrounded.connectTimes.size)
        assertEquals(1, noRtc.connectTimes.size)
    }

    private suspend fun realWait(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) { while (!condition()) delay(5) }
    }

    private fun client(transport: WebRtcTransportBridge, ws: SnapbugWebSocketClient) = SnapbugClient(
        context = SnapbugContext(),
        relayHost = "relay.snapbug.dev:443",
        roomCode = "room-1",
        webRtcTransport = transport,
        webSocketClient = ws,
        webRtcUpgradeFirstPauseMs = PAUSE,
        webRtcUpgradeMaxPauseMs = PAUSE * 8,
    )

    private companion object {
        const val PAUSE = 40L
        const val PEER_CONNECTED = """{"_relay":"peerConnected","webrtc":true}"""
    }
}

/** WebRTC whose handshakes succeed or fail in the given order (empty — always fail). */
private class UpgradeFakeTransport(private val results: ArrayDeque<Boolean>) : WebRtcTransportBridge {
    val connectTimes = mutableListOf<Long>()
    override var isConnected: Boolean = false
        private set
    override val incomingMessages: Flow<String> = emptyFlow()

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) {
        connectTimes += currentTimeMillis()
    }

    override suspend fun awaitConnected(timeoutMs: Long): Boolean =
        (results.removeFirstOrNull() ?: false).also { isConnected = it }

    override fun disconnect() {
        isConnected = false
    }

    override fun send(message: String): Boolean = isConnected
    override fun sendBinary(bytes: ByteArray): Boolean = isConnected
    override fun bufferedAmount(): Long = 0L
    override fun sendRelayText(text: String): Boolean = false
    override fun sendRelayBinary(bytes: ByteArray): Boolean = false
}

/** Relay WS that, like the real one, reports its close after [disconnect] (or a displacement). */
private class DisplaceableWebSocket : SnapbugWebSocketClient {
    val connectUrls = mutableListOf<String>()
    var connected = false
    var pendingFlushes = 0
    private var onMessage: ((String) -> Unit)? = null
    private var onClosed: (() -> Unit)? = null

    fun deliver(text: String) = onMessage?.invoke(text)

    override suspend fun connect(address: String, port: Int, onMessageReceived: (String) -> Unit, onClosed: () -> Unit) =
        error("direct connect is not expected")

    override suspend fun connectUrl(url: String, onMessageReceived: (String) -> Unit, onClosed: () -> Unit) {
        if (connected) return
        connectUrls += url
        connected = true
        onMessage = onMessageReceived
        this.onClosed = onClosed
    }

    override suspend fun disconnect() {
        if (!connected) return
        connected = false
        onClosed?.invoke()
    }

    override suspend fun sendPendingMessages() {
        pendingFlushes++
    }

    override suspend fun sendMessage(message: String): Boolean = connected
    override fun queuedBytes(): Long = 0L
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = connected
}
