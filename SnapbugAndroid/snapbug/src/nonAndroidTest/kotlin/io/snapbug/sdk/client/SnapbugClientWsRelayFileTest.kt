@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.client

import io.snapbug.sdk.model.SnapbugFileInfo
import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * WebSocket relay file path: header + binary must both go to a LIVE socket and
 * report failure loudly. A queued header replayed after reconnect (without its
 * binary frame) leaves the desktop task stuck in UPLOADING — the Initech E2E
 * P2 finding.
 */
class SnapbugClientWsRelayFileTest {

    private val infos = SnapbugFileInfo(path = "reports/screenshot.jpg", requestId = "task-123")

    @Test
    fun `ws relay file send uses immediate send for header and sends binary`() = runTest {
        val webSocketClient = ConfigurableWebSocketClient()

        sendRelayFile(
            fileBytes = byteArrayOf(1, 2, 3),
            infos = infos,
            viaWebRtc = false,
            transport = null,
            webSocketClient = webSocketClient,
            deviceId = "device-1",
            appPackageName = "io.snapbug.test",
            appInstance = 42L,
        )

        // The header must bypass the offline queue (immediate), never plain sendMessage.
        assertEquals(emptyList(), webSocketClient.queuedMessages)
        assertEquals(1, webSocketClient.immediateMessages.size)
        assertTrue(webSocketClient.immediateMessages.single().contains("\"_relay\":\"fileUpload\""))
        assertEquals(1, webSocketClient.binaryMessages.size)
        assertContentEquals(byteArrayOf(1, 2, 3), webSocketClient.binaryMessages.single())
    }

    @Test
    fun `ws relay file send fails explicitly when header cannot reach a live socket`() = runTest {
        val webSocketClient = ConfigurableWebSocketClient(immediateResult = false)

        assertFailsWith<IllegalStateException> {
            sendRelayFile(
                fileBytes = byteArrayOf(1, 2, 3),
                infos = infos,
                viaWebRtc = false,
                transport = null,
                webSocketClient = webSocketClient,
                deviceId = "device-1",
                appPackageName = "io.snapbug.test",
                appInstance = 42L,
            )
        }

        // No binary frame may follow a failed header — it would desync the
        // positional header/binary pairing on the daemon.
        assertEquals(emptyList(), webSocketClient.binaryMessages)
    }

    @Test
    fun `ws relay file send fails explicitly when binary frame is dropped`() = runTest {
        val webSocketClient = ConfigurableWebSocketClient(binaryResult = false)

        assertFailsWith<IllegalStateException> {
            sendRelayFile(
                fileBytes = byteArrayOf(1, 2, 3),
                infos = infos,
                viaWebRtc = false,
                transport = null,
                webSocketClient = webSocketClient,
                deviceId = "device-1",
                appPackageName = "io.snapbug.test",
                appInstance = 42L,
            )
        }
    }

    @Test
    fun `protocol message without offline queue fails explicitly on dead socket`() = runTest {
        val webSocketClient = ConfigurableWebSocketClient(immediateResult = false)

        assertFailsWith<IllegalStateException> {
            sendProtocolMessage(
                message = "{}",
                viaWebRtc = false,
                transport = null,
                webSocketClient = webSocketClient,
                queueIfOffline = false,
            )
        }
        assertEquals(emptyList(), webSocketClient.queuedMessages)
    }

    @Test
    fun `protocol message with offline queue keeps fire-and-forget semantics`() = runTest {
        val webSocketClient = ConfigurableWebSocketClient(sendResult = false)

        // Must not throw: queueable plugin traffic (analytics, logs) relies on
        // the offline queue and replay.
        sendProtocolMessage(
            message = "{}",
            viaWebRtc = false,
            transport = null,
            webSocketClient = webSocketClient,
            queueIfOffline = true,
        )
        assertEquals(listOf("{}"), webSocketClient.queuedMessages)
    }
}

private class ConfigurableWebSocketClient(
    private val sendResult: Boolean = true,
    private val immediateResult: Boolean = true,
    private val binaryResult: Boolean = true,
) : SnapbugWebSocketClient {
    val queuedMessages = mutableListOf<String>()
    val immediateMessages = mutableListOf<String>()
    val binaryMessages = mutableListOf<ByteArray>()

    override suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) = Unit

    override suspend fun sendPendingMessages() = Unit

    override suspend fun sendMessage(message: String): Boolean {
        queuedMessages += message
        return sendResult
    }

    override suspend fun sendMessageImmediate(message: String): Boolean {
        if (immediateResult) immediateMessages += message
        return immediateResult
    }

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean {
        if (binaryResult) binaryMessages += data
        return binaryResult
    }

    override fun queuedBytes(): Long = 0L

    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false

    override suspend fun disconnect() = Unit
}
