package io.snapbug.sdk.debugfeedback.internal

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingTimeTest {
    @Test
    fun formatsMinutesAndPaddedSeconds() {
        assertEquals("0:00", formatRecordingTime(0))
        assertEquals("0:07", formatRecordingTime(7))
        assertEquals("1:05", formatRecordingTime(65))
        assertEquals("5:00", formatRecordingTime(ANNOTATION_VOICE_MAX_SECONDS))
        assertEquals("0:00", formatRecordingTime(-3))
    }

    @Test
    fun markless_clip_minimum_is_half_a_second() {
        assertEquals(500L, ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS)
    }
}
