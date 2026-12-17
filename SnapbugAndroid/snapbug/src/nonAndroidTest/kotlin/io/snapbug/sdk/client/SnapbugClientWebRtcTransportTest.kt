@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.client

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.model.SnapbugFileInfo
import io.snapbug.sdk.model.SnapbugMessageToServer
import io.snapbug.sdk.model.toSnapbugMessageToServer
import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SnapbugClientWebRtcTransportTest {

    @Test
    fun `viaWebRtc inspector metadata send uses data channel only for debug feedback`() = runTest {
        val transport = FakeWebRtcTransport(isConnected = true)
        val webSocketClient = RecordingWebSocketClient()
        val message = SnapbugMessageToServer(
            deviceName = "Pixel",
            deviceId = "device-1",
            plugin = "debugFeedback",
            method = "create",
            body = """{"id":"task-123","message":"hello"}""",
            appName = "Snapbug Test",
            appPackageName = "io.snapbug.test",
            appInstance = 42L,
            platform = "android",
            versionName = "1.0.0",
        ).toSnapbugMessageToServer()

        sendProtocolMessage(
            message = message,
            viaWebRtc = true,
            transport = transport,
            webSocketClient = webSocketClient,
        )

        assertEquals(1, transport.textFrames.size)
        assertEquals(message, transport.textFrames.single())
        assertEquals(emptyList(), webSocketClient.textMessages)
        assertEquals(emptyList(), webSocketClient.binaryMessages)
    }

    @Test
    fun `viaWebRtc inspector metadata send fails explicitly when data channel send fails`() = runTest {
        val transport = FakeWebRtcTransportWithFailedTextSend(isConnected = true)
        val webSocketClient = RecordingWebSocketClient()
        val message = SnapbugMessageToServer(
            deviceName = "Pixel",
            deviceId = "device-1",
            plugin = "debugFeedback",
            method = "create",
            body = """{"id":"task-123","message":"hello"}""",
            appName = "Snapbug Test",
            appPackageName = "io.snapbug.test",
            appInstance = 42L,
            platform = "android",
            versionName = "1.0.0",
        ).toSnapbugMessageToServer()

        val error = assertFailsWith<IllegalStateException> {
            sendProtocolMessage(
                message = message,
                viaWebRtc = true,
                transport = transport,
                webSocketClient = webSocketClient,
            )
        }

        assertEquals("WebRTC DataChannel message send failed", error.message)
        assertEquals(emptyList(), webSocketClient.textMessages)
    }

    @Test
    fun `viaWebRtc oversized message is split into chunk frames that reassemble exactly`() = runTest {
        val transport = FakeWebRtcTransport(isConnected = true)
        val webSocketClient = RecordingWebSocketClient()
        // 400K chars with Cyrillic, quotes and surrogate pairs, like a large SharedPreferences
        // snapshot that used to close the channel.
        val body = buildString { while (length < 400_000) append("ключ\"😀value\\") }
        val message = """{"plugin":"sharedPreferences","method":"x","body":"$body"}"""

        sendProtocolMessage(
            message = message,
            viaWebRtc = true,
            transport = transport,
            webSocketClient = webSocketClient,
        )

        assertTrue(transport.textFrames.size > 1)
        val chunks = transport.textFrames.map {
            SnapbugEncoder.json.decodeFromString<WebRtcBinaryFrame.MessageChunk>(it)
        }
        transport.textFrames.forEach { assertTrue(it.encodeToByteArray().size < 64 * 1024) }
        assertEquals(1, chunks.map { it.uploadId }.distinct().size)
        assertEquals(List(chunks.size) { it }, chunks.map { it.index })
        assertTrue(chunks.all { it.count == chunks.size })
        assertEquals(message, chunks.joinToString("") { it.data })
        assertEquals(emptyList(), webSocketClient.textMessages)
    }

    @Test
    fun `viaWebRtc message frames wait until the data channel buffer drains`() = runTest {
        // The buffer is full (2 MiB) on the first two polls of each frame — libwebrtc would close the
        // channel if we kept writing; a frame goes out only once the buffer drops to the threshold.
        val readings = ArrayDeque<Long>()
        val transport = FakeWebRtcTransport(isConnected = true)
        transport.buffered = { readings.removeFirstOrNull() ?: 0L }
        transport.onSend = {
            assertTrue(readings.isEmpty(), "frame sent before the buffer drained")
            assertTrue(transport.lastBuffered <= 1L shl 20, "frame sent into a full buffer")
            repeat(2) { readings.addLast(2L shl 20) }
        }
        repeat(2) { readings.addLast(2L shl 20) }
        val message = "x".repeat(WEBRTC_MESSAGE_CHUNK_CHARS * 3)

        sendProtocolMessage(
            message = message,
            viaWebRtc = true,
            transport = transport,
            webSocketClient = RecordingWebSocketClient(),
        )

        assertEquals(3, transport.textFrames.size)
    }

    @Test
    fun `split keeps surrogate pair in one chunk`() {
        val message = "ab😀cd"
        val chunks = splitForDataChannel(message, messageId = "m", chunkChars = 3)
            .map { SnapbugEncoder.json.decodeFromString<WebRtcBinaryFrame.MessageChunk>(it).data }

        assertEquals(listOf("ab", "😀c", "d"), chunks)
    }

    @Test
    fun `viaWebRtc relay file send uses data channel frames only`() = runTest {
        val transport = FakeWebRtcTransport(isConnected = true)
        val webSocketClient = RecordingWebSocketClient()
        val infos = SnapbugFileInfo(
            path = "reports/screenshot.jpg",
            requestId = "task-123",
        )
        val fileBytes = byteArrayOf(1, 2, 3, 4)

        sendRelayFile(
            fileBytes = fileBytes,
            infos = infos,
            viaWebRtc = true,
            transport = transport,
            webSocketClient = webSocketClient,
            deviceId = "device-1",
            appPackageName = "io.snapbug.test",
            appInstance = 42L,
        )

        assertEquals(
            listOf(
                """{"_snapbug_dc_binary":true,"kind":"file","uploadId":"task-123:reports/screenshot.jpg","taskId":"task-123","path":"reports/screenshot.jpg","mimeType":"application/octet-stream","size":4,"source":"snapbug"}""",
                """{"_snapbug_dc_binary":true,"kind":"fileComplete","uploadId":"task-123:reports/screenshot.jpg","taskId":"task-123"}""",
            ),
            transport.textFrames,
        )
        assertEquals(1, transport.binaryFrames.size)
        assertContentEquals(fileBytes, transport.binaryFrames.single())
        assertEquals(emptyList(), webSocketClient.textMessages)
        assertEquals(emptyList(), webSocketClient.binaryMessages)
    }

    @Test
    fun `viaWebRtc relay file send fails explicitly when data channel binary sender is unavailable`() = runTest {
        val transport = FakeWebRtcTransportWithoutBinary(isConnected = true)

        val error = assertFailsWith<IllegalStateException> {
            sendRelayFile(
                fileBytes = byteArrayOf(9, 8, 7),
                infos = SnapbugFileInfo(path = "reports/audio.m4a", requestId = "task-456"),
                viaWebRtc = true,
                transport = transport,
                webSocketClient = RecordingWebSocketClient(),
                deviceId = "device-1",
                appPackageName = "io.snapbug.test",
                appInstance = 42L,
            )
        }

        assertEquals(
            "WebRTC DataChannel binary chunk send failed at offset=0",
            error.message,
        )
    }

    @Test
    fun `direct websocket reconnect clears stale viaWebRtc state`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true)),
            incomingMessages = MutableSharedFlow(),
        )
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )

        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)

        client.updateRelay(relayHost = null, roomCode = null)
        client.connect(onClosed = {}, onMessageReceived = {})

        assertFalse(client.viaWebRtc)

        client.send(
            plugin = "debugFeedback",
            method = "create",
            body = """{"id":"task-123","message":"hello"}""",
        )

        assertEquals(emptyList(), transport.textFrames)
        assertEquals(1, webSocketClient.textMessages.size)
    }

    @Test
    fun `relay websocket fallback clears stale viaWebRtc state after failed reconnect`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true, false)),
            incomingMessages = MutableSharedFlow(),
        )
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )

        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)

        client.connect(onClosed = {}, onMessageReceived = {})

        assertFalse(client.viaWebRtc)

        client.send(
            plugin = "debugFeedback",
            method = "create",
            body = """{"id":"task-456","message":"hello"}""",
        )

        assertEquals(emptyList(), transport.textFrames)
        assertEquals(1, webSocketClient.textMessages.size)
        assertEquals(listOf("wss://relay.snapbug.dev:443/relay/room-123?role=mobile"), webSocketClient.connectUrls)
    }

    @Test
    fun `failed data channel send falls back to the relay queue instead of throwing`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true)),
            incomingMessages = MutableSharedFlow(),
        )
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )
        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)
        transport.failSend = true

        client.send(plugin = "network", method = "request", body = """{"id":"r1"}""")

        assertFalse(client.viaWebRtc)
        assertEquals(1, webSocketClient.textMessages.size)
    }

    @Test
    fun `failed data channel sendImmediate still reports the failure to its caller`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true)),
            incomingMessages = MutableSharedFlow(),
        )
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = RecordingWebSocketClient(),
        )
        client.connect(onClosed = {}, onMessageReceived = {})
        transport.failSend = true

        assertFailsWith<IllegalStateException> {
            client.sendImmediate(plugin = "debugFeedback", method = "create", body = "{}")
        }
    }

    @Test
    fun `sendPendingMessages skips websocket flush while viaWebRtc and resumes after websocket reconnect`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true)),
            incomingMessages = MutableSharedFlow(),
        )
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )

        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)

        client.sendPendingMessages()
        assertEquals(0, webSocketClient.sendPendingMessagesCalls)

        client.updateRelay(relayHost = null, roomCode = null)
        client.connect(onClosed = {}, onMessageReceived = {})

        client.sendPendingMessages()
        assertEquals(1, webSocketClient.sendPendingMessagesCalls)
    }

    @Test
    fun `binary frame is refused while the data channel is down instead of going to websocket`() = runTest {
        val transport = SwitchableWebRtcTransport(connected = true)
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )
        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)

        assertTrue(client.sendBinaryFrame(byteArrayOf(1)))
        assertEquals(1, transport.binaryFrames.size)

        transport.connected = false
        assertFalse(client.sendBinaryFrame(byteArrayOf(2)))
        assertEquals(1, transport.binaryFrames.size)
        assertEquals(emptyList(), webSocketClient.binaryFrames)
    }

    @Test
    fun `a send that finds the data channel down reports the close once so the SDK reconnects`() = runTest {
        // The send cleared the WebRTC state and cancelled the liveness poll with it, so the close
        // was never reported and the SDK stayed "connected" after a desktop restart.
        val transport = SwitchableWebRtcTransport(connected = true)
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = RecordingWebSocketClient(),
        )
        var closes = 0
        client.connect(onClosed = { closes++ }, onMessageReceived = {})
        assertTrue(client.viaWebRtc)

        transport.connected = false
        client.send(plugin = "performance", method = "metrics", body = "{}")
        client.send(plugin = "performance", method = "metrics", body = "{}")

        assertFalse(client.viaWebRtc)
        assertEquals(1, closes)
    }

    @Test
    fun `transport epoch changes on every connect`() = runTest {
        val transport = FakeWebRtcTransport(
            awaitConnectedResults = ArrayDeque(listOf(true, false)),
            incomingMessages = MutableSharedFlow(),
        )
        val client = createClient(
            webRtcTransport = transport,
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = RecordingWebSocketClient(),
        )
        val initial = client.transportEpoch()

        client.connect(onClosed = {}, onMessageReceived = {})
        assertTrue(client.viaWebRtc)
        val overDataChannel = client.transportEpoch()
        assertNotEquals(initial, overDataChannel)

        // WebRTC didn't come up, so fall back to the relay WS: a different connection.
        client.connect(onClosed = {}, onMessageReceived = {})
        assertFalse(client.viaWebRtc)
        assertNotEquals(overDataChannel, client.transportEpoch())
    }

    @Test
    fun `closed websocket changes the transport epoch and still reports the close`() = runTest {
        val webSocketClient = RecordingWebSocketClient()
        val client = createClient(
            webRtcTransport = FakeWebRtcTransport(awaitConnectedResults = ArrayDeque(listOf(false)), isConnected = false),
            relayHost = "relay.snapbug.dev:443",
            roomCode = "room-123",
            webSocketClient = webSocketClient,
        )
        var closes = 0
        client.connect(onClosed = { closes++ }, onMessageReceived = {})
        val connected = client.transportEpoch()

        webSocketClient.lastOnClosed!!.invoke()

        assertNotEquals(connected, client.transportEpoch())
        assertEquals(1, closes)
    }
}

private class SwitchableWebRtcTransport(
    var connected: Boolean,
) : WebRtcTransportBridge {
    override val isConnected: Boolean get() = connected
    override val incomingMessages: Flow<String> = MutableSharedFlow()
    val binaryFrames = mutableListOf<ByteArray>()

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) = Unit

    override fun send(message: String): Boolean = connected

    override fun sendBinary(bytes: ByteArray): Boolean {
        binaryFrames += bytes
        return true
    }

    override fun sendRelayText(text: String): Boolean = false

    override fun sendRelayBinary(bytes: ByteArray): Boolean = false

    override fun bufferedAmount(): Long = 0L

    override fun disconnect() = Unit

    override suspend fun awaitConnected(timeoutMs: Long): Boolean = connected
}

private class FakeWebRtcTransport(
    private val awaitConnectedResults: ArrayDeque<Boolean> = ArrayDeque(listOf(true)),
    override val incomingMessages: Flow<String> = emptyFlow(),
    override val isConnected: Boolean = true,
) : WebRtcTransportBridge {
    val textFrames = mutableListOf<String>()
    val binaryFrames = mutableListOf<ByteArray>()
    var disconnectCalls: Int = 0
    var buffered: () -> Long = { 0L }
    var lastBuffered: Long = 0L
    var onSend: () -> Unit = {}
    var failSend: Boolean = false

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) = Unit

    override fun send(message: String): Boolean {
        if (failSend) return false
        onSend()
        textFrames += message
        return true
    }

    override fun sendBinary(bytes: ByteArray): Boolean {
        binaryFrames += bytes
        return true
    }

    override fun sendRelayText(text: String): Boolean = false

    override fun sendRelayBinary(bytes: ByteArray): Boolean = false

    override fun bufferedAmount(): Long = buffered().also { lastBuffered = it }

    override fun disconnect() {
        disconnectCalls += 1
    }

    override suspend fun awaitConnected(timeoutMs: Long): Boolean =
        awaitConnectedResults.removeFirstOrNull() ?: isConnected
}

private class FakeWebRtcTransportWithoutBinary(
    override val isConnected: Boolean,
) : WebRtcTransportBridge {
    override val incomingMessages: Flow<String> = emptyFlow()

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) = Unit

    override fun send(message: String): Boolean = true

    override fun sendBinary(bytes: ByteArray): Boolean = false

    override fun sendRelayText(text: String): Boolean = false

    override fun sendRelayBinary(bytes: ByteArray): Boolean = false

    override fun bufferedAmount(): Long = 0L

    override fun disconnect() = Unit

    override suspend fun awaitConnected(timeoutMs: Long): Boolean = isConnected
}

private class FakeWebRtcTransportWithFailedTextSend(
    override val isConnected: Boolean,
) : WebRtcTransportBridge {
    override val incomingMessages: Flow<String> = emptyFlow()

    override fun connect(relayHost: String, roomCode: String, token: String?, identity: String) = Unit

    override fun send(message: String): Boolean = false

    override fun sendBinary(bytes: ByteArray): Boolean = true

    override fun sendRelayText(text: String): Boolean = false

    override fun sendRelayBinary(bytes: ByteArray): Boolean = false

    override fun bufferedAmount(): Long = 0L

    override fun disconnect() = Unit

    override suspend fun awaitConnected(timeoutMs: Long): Boolean = isConnected
}

private class RecordingWebSocketClient : SnapbugWebSocketClient {
    val connectAddresses = mutableListOf<String>()
    val connectPorts = mutableListOf<Int>()
    val connectUrls = mutableListOf<String>()
    var sendPendingMessagesCalls: Int = 0
    val textMessages = mutableListOf<String>()
    val binaryMessages = mutableListOf<ByteArray>()
    val binaryFrames = mutableListOf<ByteArray>()
    var lastOnClosed: (() -> Unit)? = null

    override suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        connectAddresses += address
        connectPorts += port
        lastOnClosed = onClosed
    }

    override suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        // The installation the SDK names to the relay is covered by RelayUrlTest.
        connectUrls += url.replace(Regex("&(device|app|name)=[^&]*"), "")
        lastOnClosed = onClosed
    }

    override suspend fun sendPendingMessages() {
        sendPendingMessagesCalls += 1
    }

    override suspend fun sendMessage(message: String): Boolean {
        textMessages += message
        return true
    }

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean {
        binaryMessages += data
        return true
    }

    override fun queuedBytes(): Long = 0L

    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean {
        binaryFrames += bytes
        return true
    }

    override suspend fun disconnect() = Unit
}

private fun createClient(
    webRtcTransport: WebRtcTransportBridge,
    relayHost: String?,
    roomCode: String?,
    webSocketClient: SnapbugWebSocketClient,
): SnapbugClient {
    return SnapbugClient(
        context = SnapbugContext(),
        relayHost = relayHost,
        roomCode = roomCode,
        webRtcTransport = webRtcTransport,
        webSocketClient = webSocketClient,
    )
}
