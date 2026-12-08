package io.snapbug.sdk.debugfeedback.internal

import kotlin.test.Test
import kotlin.test.assertTrue

class ThreadDumpTest {
    @Test
    fun capturesCurrentThreadAndIsNonEmpty() {
        val dump = captureThreadDump()
        assertTrue(dump.isNotBlank(), "dump must not be blank")
        assertTrue(dump.contains("main") || dump.contains("Test worker"),
            "dump should name at least one running thread, was:\n$dump")
        assertTrue(dump.contains("at "), "dump should contain stack frames")
    }
}
