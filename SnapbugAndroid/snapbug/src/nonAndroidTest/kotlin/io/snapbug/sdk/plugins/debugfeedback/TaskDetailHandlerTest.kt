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

class TaskDetailHandlerTest {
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

    @Test fun `taskDetailResponse updates detail flow`() = runTest {
        val p = newPlugin()
        p.onMessageReceived("taskDetailResponse",
            """{"taskId":"a","status":"DONE","description":"d","availableImageKinds":["after"]}""")
        assertEquals("a", p.taskDetail.value?.taskId)
        assertEquals(listOf("after"), p.taskDetail.value?.availableImageKinds)
    }

    @Test fun `taskImageResponse stores bytes by key`() = runTest {
        val p = newPlugin()
        p.onMessageReceived("taskImageResponse", """{"taskId":"a","kind":"after","base64":"AAAA"}""")
        assertEquals(true, p.taskImages.value.containsKey("a:after"))
    }
}
