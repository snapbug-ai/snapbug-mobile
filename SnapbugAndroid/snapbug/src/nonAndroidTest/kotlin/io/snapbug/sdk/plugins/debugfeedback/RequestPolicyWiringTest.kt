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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Covers the report-data-consent policy wiring added on top of
 * [SnapbugDebugFeedbackPlugin]:
 *  (a) [SnapbugDebugFeedbackPlugin.onConnectedToServer] queues a
 *      `requestPolicy` send (not `sendImmediate` — see [requestPolicySend]
 *      doc for why a queued/late replay is fine here, unlike report parts);
 *  (b) an inbound `ToDevice.debugFeedback.policy` message is forwarded
 *      verbatim onto [SnapbugDebugFeedbackPlugin.policyUpdates] for the
 *      debug-feedback-side (`mobileMain`) [io.snapbug.sdk.debugfeedback.consent.ConsentPolicyBridge]
 *      to decode/cache (this module cannot depend on debug-feedback (`mobileMain`)).
 */
class RequestPolicyWiringTest {

    private data class RecordedSend(val plugin: String, val method: String, val body: String)

    private class RecordingMessageSender : SnapbugMessageSender {
        val sends = mutableListOf<RecordedSend>()
        override suspend fun send(plugin: String, method: String, body: String) {
            sends += RecordedSend(plugin, method, body)
        }
        override suspend fun sendImmediate(plugin: String, method: String, body: String) {
            throw AssertionError(
                "requestPolicy must use the queued send (plain send), not sendImmediate — " +
                    "sendImmediate bypasses the offline queue and is reserved for report parts " +
                    "(startTask/timelineSnapshot/completeTask) where a late replay would create " +
                    "a ghost UPLOADING task on the desktop."
            )
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private class FakeFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }

    private fun CoroutineScope.newPlugin(sender: SnapbugMessageSender) = SnapbugDebugFeedbackPluginImpl(
        sender = sender,
        fileSender = FakeFileSender(),
        binarySender = RefusingBinarySender,
        coroutineScope = this,
    )

    @Test
    fun `onConnectedToServer queues a RequestPolicy send via the plain queued path`() = runTest {
        val sender = RecordingMessageSender()
        val plugin = newPlugin(sender)

        plugin.onConnectedToServer()
        yield() // let the fire-and-forget launch inside requestPolicy() run

        val policySends = sender.sends.filter { it.method == Protocol.FromDevice.DebugFeedback.Method.RequestPolicy }
        assertEquals(1, policySends.size, "exactly one requestPolicy send expected")
        assertEquals(Protocol.FromDevice.DebugFeedback.Plugin, policySends[0].plugin)
        assertEquals("{}", policySends[0].body)
    }

    @Test
    fun `onMessageReceived Policy forwards the raw body onto policyUpdates`() = runTest {
        val plugin = newPlugin(RecordingMessageSender())
        val received = mutableListOf<String>()
        val collector = launch { plugin.policyUpdates.collect { received.add(it) } }
        yield()

        val rawBody = """{"consentCategories":["network","logs"]}"""
        plugin.onMessageReceived(Protocol.ToDevice.DebugFeedback.Method.Policy, rawBody)
        yield()
        collector.cancel()

        assertEquals(1, received.size, "exactly one policy update expected")
        assertEquals(rawBody, received[0], "the plugin must forward the body verbatim, undecoded")
    }

    @Test
    fun `policyUpdates has replay so a late subscriber still sees the last policy`() = runTest {
        val plugin = newPlugin(RecordingMessageSender())
        val rawBody = """{"consentCategories":[]}"""

        // Emit before anyone is subscribed (mirrors the real startup race: the
        // policy can arrive before the debug-feedback bridge (`mobileMain`) attaches).
        plugin.onMessageReceived(Protocol.ToDevice.DebugFeedback.Method.Policy, rawBody)

        val received = mutableListOf<String>()
        val collector = launch { plugin.policyUpdates.collect { received.add(it) } }
        yield()
        collector.cancel()

        assertTrue(received.isNotEmpty(), "a late subscriber must still receive the replayed policy")
        assertEquals(rawBody, received.first())
    }
}
