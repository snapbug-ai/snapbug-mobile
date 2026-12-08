@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TaskFlowHandlerTest {

    private class FakeMessageSender : SnapbugMessageSender {
        override suspend fun send(plugin: String, method: String, body: String) = Unit
        override suspend fun sendPendingMessages() = Unit
    }

    private class FakeFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }

    private fun CoroutineScope.newPlugin() = SnapbugDebugFeedbackPluginImpl(
        sender = FakeMessageSender(),
        fileSender = FakeFileSender(),
        binarySender = RefusingBinarySender,
        coroutineScope = this,
    )

    @Test fun `taskList populates tasks flow`() = runTest {
        val p = newPlugin()
        p.onMessageReceived(
            "taskList",
            """{"tasks":[{"id":"a","status":"PROCESSING"},{"id":"b","status":"DONE"}]}""",
        )
        assertEquals(2, p.tasks.value?.size)
        assertEquals("DONE", p.tasks.value?.first { it.id == "b" }?.status)
    }

    @Test fun `taskStatusUpdate patches matching task in place`() = runTest {
        val p = newPlugin()
        p.onMessageReceived("taskList", """{"tasks":[{"id":"a","status":"PROCESSING"}]}""")
        p.onMessageReceived("taskStatusUpdate", """{"taskId":"a","status":"DONE"}""")
        assertEquals("DONE", p.tasks.value?.first { it.id == "a" }?.status)
    }

    @Test fun `taskStatusUpdate for unknown id is ignored safely`() = runTest {
        val p = newPlugin()
        p.onMessageReceived("taskStatusUpdate", """{"taskId":"x","status":"DONE"}""")
        assertNull(p.tasks.value)
    }
}
