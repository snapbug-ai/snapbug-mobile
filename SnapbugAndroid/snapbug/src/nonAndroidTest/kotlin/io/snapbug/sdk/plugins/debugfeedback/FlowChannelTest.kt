@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The plugin is only a pipe for Flow chat/runs: parsing lives in debugfeedback/flow. */
class FlowChannelTest {

    private class RecordingSender : SnapbugMessageSender {
        val sent = mutableListOf<Triple<String, String, String>>()
        override suspend fun send(plugin: String, method: String, body: String) {
            sent += Triple(plugin, method, body)
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private class FakeFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }

    private fun CoroutineScope.newPlugin(sender: SnapbugMessageSender = RecordingSender()) = SnapbugDebugFeedbackPluginImpl(
        sender = sender,
        fileSender = FakeFileSender(),
        binarySender = RefusingBinarySender,
        coroutineScope = this,
    )

    @Test fun `flow message from desktop is forwarded verbatim`() = runTest {
        val p = newPlugin()
        val got = async { p.flowEvents.first() }
        runCurrent()

        p.onMessageReceived(Protocol.ToDevice.DebugFeedback.Method.ChatMessage, """{"chatId":"c1"}""")

        assertEquals(FlowEvent(Protocol.ToDevice.DebugFeedback.Method.ChatMessage, """{"chatId":"c1"}"""), got.await())
    }

    @Test fun `connect emits CONNECTED`() = runTest {
        val p = newPlugin()
        val got = async { p.flowEvents.first() }
        runCurrent()

        p.onConnectedToServer()

        assertEquals(FlowEvent.CONNECTED, got.await().method)
    }

    @Test fun `sendFlow goes to debugFeedback plugin`() = runTest {
        val sender = RecordingSender()
        val p = newPlugin(sender)

        p.sendFlow(Protocol.FromDevice.DebugFeedback.Method.ChatSend, """{"chatId":"c1"}""")
        runCurrent()

        assertEquals(
            Triple(Protocol.FromDevice.DebugFeedback.Plugin, Protocol.FromDevice.DebugFeedback.Method.ChatSend, """{"chatId":"c1"}"""),
            sender.sent.last(),
        )
    }
}
