package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineSnapshotJsonTest {

    @AfterTest
    fun tearDown() = TimelineStore.shutdown()

    @Test
    fun `no json when the timeline is not collecting`() {
        TimelineStore.shutdown()
        assertNull(TimelineSnapshotJson.build(taskId = "task-1"))
    }

    @Test
    fun `json carries the task id and the recorded events`() {
        TimelineStore.configure(maxEvents = 10, maxAgeSeconds = 180, screenNameProvider = { "Home" })
        TimelineStore.record { ts, screen ->
            TimelineEvent.Tap(tsMs = ts, screen = screen, x = 3, y = 4, target = "save_button")
        }

        val json = TimelineSnapshotJson.build(taskId = "task-1")!!

        assertTrue(json.contains("\"taskId\":\"task-1\""), json)
        assertTrue(json.contains("\"kind\":\"tap\""), json)
        assertTrue(json.contains("\"target\":\"save_button\""), json)
        assertTrue(json.contains("\"screen_at_capture\":\"Home\""), json)
    }
}
