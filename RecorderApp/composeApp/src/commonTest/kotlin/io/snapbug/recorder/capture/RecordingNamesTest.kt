package io.snapbug.recorder.capture

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingNamesTest {
    @Test
    fun onlyFinishedMp4sOldestFirst() {
        assertEquals(
            listOf("rec-1734200000.mp4", "rec-1734200100.mp4"),
            finishedRecordings(listOf("rec-1734200100.mp4", "rec-1734200200.mp4.partial", ".DS_Store", "rec-1734200000.mp4")),
        )
    }
}
