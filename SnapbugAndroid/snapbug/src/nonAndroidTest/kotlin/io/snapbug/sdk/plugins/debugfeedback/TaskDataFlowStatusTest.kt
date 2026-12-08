package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TaskDataFlowStatusTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `parses flowStatus on task summary when present`() {
        val raw = """{"tasks":[{"id":"r1","status":"DONE","flowStatus":"started"}]}"""
        val parsed = json.decodeFromString(TaskListBody.serializer(), raw)
        assertEquals("started", parsed.tasks[0].flowStatus)
    }

    @Test fun `flowStatus on task summary is null when absent`() {
        val raw = """{"tasks":[{"id":"r1","status":"DONE"}]}"""
        val parsed = json.decodeFromString(TaskListBody.serializer(), raw)
        assertNull(parsed.tasks[0].flowStatus)
    }

    @Test fun `parses flowStatus on task detail when present`() {
        val raw = """{"taskId":"r1","status":"DONE","flowStatus":"done"}"""
        val parsed = json.decodeFromString(TaskDetail.serializer(), raw)
        assertEquals("done", parsed.flowStatus)
    }
}
