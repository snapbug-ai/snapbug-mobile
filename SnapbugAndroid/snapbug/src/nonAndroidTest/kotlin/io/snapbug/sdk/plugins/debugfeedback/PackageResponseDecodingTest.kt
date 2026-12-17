@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugBinarySender
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Plugin side of the `.snapbug` package transfer protocol: desktop replies are parsed into
 * [PackageResponse], and offer and end bypass the offline queue.
 */
class PackageResponseDecodingTest {

    private data class RecordedSend(val plugin: String, val method: String, val body: String)

    private class RecordingMessageSender : SnapbugMessageSender {
        val immediate = mutableListOf<RecordedSend>()
        override suspend fun send(plugin: String, method: String, body: String) {
            throw AssertionError("пакетные сообщения обязаны идти через sendImmediate, не через очередь")
        }
        override suspend fun sendImmediate(plugin: String, method: String, body: String) {
            immediate += RecordedSend(plugin, method, body)
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private class FakeFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }

    private class EpochBinarySender(var epoch: Long) : SnapbugBinarySender {
        override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false
        override fun transportEpoch(): Long = epoch
    }

    private fun CoroutineScope.newPlugin(
        sender: SnapbugMessageSender = RecordingMessageSender(),
        binarySender: SnapbugBinarySender = RefusingBinarySender,
    ) = SnapbugDebugFeedbackPluginImpl(
        sender = sender,
        fileSender = FakeFileSender(),
        binarySender = binarySender,
        coroutineScope = this,
    )

    /** Feeds one incoming message and returns everything the plugin emitted to packageResponses. */
    private suspend fun CoroutineScope.receive(method: String, body: String): List<PackageResponse> {
        val plugin = newPlugin()
        val received = mutableListOf<PackageResponse>()
        val collector = launch { plugin.packageResponses.collect { received += it } }
        yield()
        plugin.onMessageReceived(method, body)
        yield()
        collector.cancel()
        return received
    }

    @Test
    fun `packageAccept decodes into Accept with offset`() = runTest {
        val received = receive(
            Protocol.ToDevice.DebugFeedback.Method.PackageAccept,
            """{"reportId":"r1","transferId":"t0000001","offset":65536}""",
        )
        assertEquals(listOf<PackageResponse>(PackageResponse.Accept("r1", "t0000001", 65536)), received)
    }

    @Test
    fun `packageAck decodes into Ack`() = runTest {
        val received = receive(
            Protocol.ToDevice.DebugFeedback.Method.PackageAck,
            """{"reportId":"r1","transferId":"t0000001","taskId":"r1"}""",
        )
        assertEquals(listOf<PackageResponse>(PackageResponse.Ack("r1", "t0000001", "r1")), received)
    }

    @Test
    fun `packageReject decodes into Reject`() = runTest {
        val received = receive(
            Protocol.ToDevice.DebugFeedback.Method.PackageReject,
            """{"reportId":"r1","transferId":"t0000001","reason":"too_large","restart":false}""",
        )
        assertEquals(
            listOf<PackageResponse>(PackageResponse.Reject("r1", "t0000001", "too_large", restart = false)),
            received,
        )
    }

    @Test
    fun `broken body emits nothing and does not throw`() = runTest {
        val methods = listOf(
            Protocol.ToDevice.DebugFeedback.Method.PackageAccept,
            Protocol.ToDevice.DebugFeedback.Method.PackageAck,
            Protocol.ToDevice.DebugFeedback.Method.PackageReject,
        )
        for (method in methods) {
            assertTrue(receive(method, "{not json").isEmpty(), "$method: битое тело не должно давать ответ")
            assertTrue(receive(method, """{"reportId":"r1"}""").isEmpty(), "$method: неполное тело не должно давать ответ")
        }
    }

    @Test
    fun `response without transferId emits nothing`() = runTest {
        val bodies = mapOf(
            Protocol.ToDevice.DebugFeedback.Method.PackageAccept to """{"reportId":"r1","offset":0}""",
            Protocol.ToDevice.DebugFeedback.Method.PackageAck to """{"reportId":"r1","taskId":"r1"}""",
            Protocol.ToDevice.DebugFeedback.Method.PackageReject to """{"reportId":"r1","reason":"x","restart":true}""",
        )
        for ((method, body) in bodies) {
            assertTrue(receive(method, body).isEmpty(), "$method: ответ без transferId не сопоставить с попыткой")
        }
    }

    @Test
    fun `packageTransportEpoch mirrors the binary sender`() = runTest {
        val binarySender = EpochBinarySender(epoch = 3)
        val plugin = newPlugin(binarySender = binarySender)
        assertEquals(3L, plugin.packageTransportEpoch())
        binarySender.epoch = 4
        assertEquals(4L, plugin.packageTransportEpoch())
    }

    @Test
    fun `sendPackageOffer goes through sendImmediate with reportId transferId size sha256`() = runTest {
        val sender = RecordingMessageSender()
        val plugin = newPlugin(sender)

        plugin.sendPackageOffer(reportId = "r1", transferId = "t0000001", size = 10, sha256 = "abc123")

        assertEquals(1, sender.immediate.size)
        val sent = sender.immediate.single()
        assertEquals(Protocol.FromDevice.DebugFeedback.Plugin, sent.plugin)
        assertEquals(Protocol.FromDevice.DebugFeedback.Method.PackageOffer, sent.method)
        assertEquals(
            buildJsonObject {
                put("reportId", JsonPrimitive("r1"))
                put("transferId", JsonPrimitive("t0000001"))
                put("size", JsonPrimitive(10))
                put("sha256", JsonPrimitive("abc123"))
            },
            Json.parseToJsonElement(sent.body),
        )
    }

    @Test
    fun `sendPackageEnd goes through sendImmediate with reportId and transferId`() = runTest {
        val sender = RecordingMessageSender()
        val plugin = newPlugin(sender)

        plugin.sendPackageEnd(reportId = "r1", transferId = "t0000001")

        val sent = sender.immediate.single()
        assertEquals(Protocol.FromDevice.DebugFeedback.Method.PackageEnd, sent.method)
        assertEquals(
            buildJsonObject {
                put("reportId", JsonPrimitive("r1"))
                put("transferId", JsonPrimitive("t0000001"))
            },
            Json.parseToJsonElement(sent.body),
        )
    }
}
