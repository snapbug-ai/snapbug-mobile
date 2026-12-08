package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class TaskDetailParseTest {
    private val json = Json { ignoreUnknownKeys = true }
    @Test fun `parses task detail`() {
        val raw = """{"taskId":"a","status":"DONE","description":"d","diffSummary":"+1 -1","log":"built","availableImageKinds":["before","after"]}"""
        val d = json.decodeFromString(TaskDetail.serializer(), raw)
        assertEquals("a", d.taskId)
        assertEquals(listOf("before", "after"), d.availableImageKinds)
    }
    @Test fun `parses task image response`() {
        val raw = """{"taskId":"a","kind":"after","base64":"AAAA"}"""
        val r = json.decodeFromString(TaskImageResponseBody.serializer(), raw)
        assertEquals("after", r.kind)
        assertEquals("AAAA", r.base64)
    }
}
