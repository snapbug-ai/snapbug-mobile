@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Контракт протокола передачи пакета `.snapbug` со стороны устройства.
 *
 * Литералы ниже — общий эталон для устройства и десктопа: ровно те же строки проверяет
 * контрактный тест десктопа. Менять их можно только в обоих тестах сразу — иначе одна
 * сторона молча перестанет понимать другую. Сравнение идёт разбором JSON, поэтому порядок
 * полей не важен, а лишнее или пропавшее поле — важно.
 */
class PackageProtocolContractTest {

    private companion object {
        const val OFFER = """{"reportId":"r1","transferId":"t0123456789abcdef","size":10,"sha256":"0000000000000000000000000000000000000000000000000000000000000000"}"""
        const val END = """{"reportId":"r1","transferId":"t0123456789abcdef"}"""
        const val ACCEPT = """{"reportId":"r1","transferId":"t0123456789abcdef","offset":4}"""
        const val ACK = """{"reportId":"r1","transferId":"t0123456789abcdef","taskId":"r1"}"""
        const val REJECT = """{"reportId":"r1","transferId":"t0123456789abcdef","reason":"too_large","restart":false}"""

        const val REPORT_ID = "r1"
        const val TRANSFER_ID = "t0123456789abcdef"
    }

    private data class Sent(val plugin: String, val method: String, val body: String)

    private class RecordingMessageSender : SnapbugMessageSender {
        val immediate = mutableListOf<Sent>()
        override suspend fun send(plugin: String, method: String, body: String) {
            throw AssertionError("сообщения пакета обязаны идти через sendImmediate")
        }
        override suspend fun sendImmediate(plugin: String, method: String, body: String) {
            immediate += Sent(plugin, method, body)
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private class NoopFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }

    private fun CoroutineScope.newPlugin(sender: SnapbugMessageSender = RecordingMessageSender()) =
        SnapbugDebugFeedbackPluginImpl(
            sender = sender,
            fileSender = NoopFileSender(),
            binarySender = RefusingBinarySender,
            coroutineScope = this,
        )

    private suspend fun CoroutineScope.decode(method: String, body: String): List<PackageResponse> {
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
    fun `offer is encoded exactly as the contract literal`() = runTest {
        val sender = RecordingMessageSender()
        newPlugin(sender).sendPackageOffer(
            reportId = REPORT_ID,
            transferId = TRANSFER_ID,
            size = 10,
            sha256 = "0".repeat(64),
        )

        val sent = sender.immediate.single()
        assertEquals(Protocol.FromDevice.DebugFeedback.Plugin, sent.plugin)
        assertEquals("packageOffer", sent.method)
        assertEquals(Json.parseToJsonElement(OFFER), Json.parseToJsonElement(sent.body))
    }

    @Test
    fun `end is encoded exactly as the contract literal`() = runTest {
        val sender = RecordingMessageSender()
        newPlugin(sender).sendPackageEnd(reportId = REPORT_ID, transferId = TRANSFER_ID)

        val sent = sender.immediate.single()
        assertEquals(Protocol.FromDevice.DebugFeedback.Plugin, sent.plugin)
        assertEquals("packageEnd", sent.method)
        assertEquals(Json.parseToJsonElement(END), Json.parseToJsonElement(sent.body))
    }

    @Test
    fun `accept literal decodes into Accept`() = runTest {
        assertEquals(
            listOf<PackageResponse>(PackageResponse.Accept(REPORT_ID, TRANSFER_ID, offset = 4)),
            decode("packageAccept", ACCEPT),
        )
    }

    @Test
    fun `ack literal decodes into Ack`() = runTest {
        assertEquals(
            listOf<PackageResponse>(PackageResponse.Ack(REPORT_ID, TRANSFER_ID, taskId = "r1")),
            decode("packageAck", ACK),
        )
    }

    @Test
    fun `reject literal decodes into Reject`() = runTest {
        assertEquals(
            listOf<PackageResponse>(PackageResponse.Reject(REPORT_ID, TRANSFER_ID, reason = "too_large", restart = false)),
            decode("packageReject", REJECT),
        )
    }
}
