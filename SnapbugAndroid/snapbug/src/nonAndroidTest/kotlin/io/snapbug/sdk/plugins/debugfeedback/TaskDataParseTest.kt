package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class TaskDataParseTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `parses task list body`() {
        val raw = """{"tasks":[{"id":"rec-1","status":"PROCESSING","description":"увеличь шрифт","createdAtMs":123}]}"""
        val parsed = json.decodeFromString(TaskListBody.serializer(), raw)
        assertEquals(1, parsed.tasks.size)
        assertEquals("rec-1", parsed.tasks[0].id)
        assertEquals("PROCESSING", parsed.tasks[0].status)
    }

    @Test fun `parses task status update body`() {
        val raw = """{"taskId":"rec-1","status":"DONE"}"""
        val parsed = json.decodeFromString(TaskStatusUpdateBody.serializer(), raw)
        assertEquals("rec-1", parsed.taskId)
        assertEquals("DONE", parsed.status)
    }
}
