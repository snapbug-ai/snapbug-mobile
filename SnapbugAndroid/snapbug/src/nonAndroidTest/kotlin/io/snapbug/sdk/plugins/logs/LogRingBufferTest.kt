package io.snapbug.sdk.plugins.logs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LogRingBufferTest {
    @Test fun keepsLastN() {
        val buf = LogRingBuffer(maxLines = 3)
        (1..5).forEach { buf.add("line$it") }
        val snap = buf.snapshot()
        assertEquals(3, snap.size)
        assertEquals(listOf("line3", "line4", "line5"), snap)
    }
    @Test fun emptyByDefault() { assertTrue(LogRingBuffer(3).snapshot().isEmpty()) }
}
