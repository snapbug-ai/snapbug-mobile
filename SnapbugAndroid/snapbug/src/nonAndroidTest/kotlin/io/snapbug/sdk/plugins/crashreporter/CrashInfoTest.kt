package io.snapbug.sdk.plugins.crashreporter

import kotlin.test.Test
import kotlin.test.assertEquals

class CrashInfoTest {
    @Test
    fun holdsTypeMessageAndStack() {
        val info = CrashInfo(type = "IllegalStateException", message = "boom", stackTrace = "at Foo.bar")
        assertEquals("IllegalStateException", info.type)
        assertEquals("boom", info.message)
        assertEquals("at Foo.bar", info.stackTrace)
    }
}
