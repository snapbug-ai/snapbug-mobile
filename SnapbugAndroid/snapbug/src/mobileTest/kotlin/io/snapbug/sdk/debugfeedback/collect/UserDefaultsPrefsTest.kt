package io.snapbug.sdk.debugfeedback.collect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserDefaultsPrefsTest {
    @Test
    fun serializesEntriesUnderUserDefaultsFile() {
        val json = userDefaultsPrefsJson(mapOf("token" to "abc", "count" to "3"))
        assertTrue(json.contains("\"file\":\"NSUserDefaults\""))
        assertTrue(json.contains("\"key\":\"token\""))
        assertTrue(json.contains("\"value\":\"abc\""))
        assertTrue(json.contains("\"key\":\"count\""))
    }

    @Test
    fun emptyMapProducesSingleEmptyFile() {
        assertEquals("[{\"file\":\"NSUserDefaults\",\"entries\":[]}]", userDefaultsPrefsJson(emptyMap()))
    }
}
