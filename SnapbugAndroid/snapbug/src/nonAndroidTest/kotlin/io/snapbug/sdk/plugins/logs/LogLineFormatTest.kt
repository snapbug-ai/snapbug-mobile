package io.snapbug.sdk.plugins.logs

import kotlin.test.Test
import kotlin.test.assertEquals

class LogLineFormatTest {
    @Test
    fun formatsLevelTagMessage() {
        assertEquals("I/stdout: hello world", formatLogLine("I", "stdout", "hello world"))
    }

    @Test
    fun blankTagStillFormats() {
        assertEquals("W/stderr: boom", formatLogLine("W", "stderr", "boom"))
    }
}
