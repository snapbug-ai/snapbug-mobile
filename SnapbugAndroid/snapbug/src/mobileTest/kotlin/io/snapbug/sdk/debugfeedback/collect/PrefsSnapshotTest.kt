package io.snapbug.sdk.debugfeedback.collect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrefsSnapshotTest {

    @Test fun serializesFilesAndEntriesInOrder() {
        val files = listOf(
            PrefsFile(
                file = "app_prefs",
                entries = listOf(
                    PrefEntry("userId", "42"),
                    PrefEntry("darkMode", "true"),
                ),
            ),
        )

        val json = prefsToJson(files)

        assertEquals(
            """[{"file":"app_prefs","entries":[{"key":"userId","value":"42"},{"key":"darkMode","value":"true"}]}]""",
            json,
        )
    }

    @Test fun serializesMultipleFiles() {
        val files = listOf(
            PrefsFile("a", listOf(PrefEntry("k1", "v1"))),
            PrefsFile("b", emptyList()),
        )

        val json = prefsToJson(files)

        assertTrue(json.contains(""""file":"a""""))
        assertTrue(json.contains(""""file":"b""""))
        assertTrue(json.contains(""""entries":[]"""))
    }

    @Test fun emptyListSerializesToEmptyArray() {
        assertEquals("[]", prefsToJson(emptyList()))
    }

    @Test fun nullValueIsStringifiedByCaller() {
        // Callers are expected to pre-convert null pref values to the literal
        // string "null" (mirrors SharedPreferences.getAll()'s Any? contract) —
        // the serializer itself only ever sees strings.
        val files = listOf(PrefsFile("f", listOf(PrefEntry("k", "null"))))

        assertEquals(
            """[{"file":"f","entries":[{"key":"k","value":"null"}]}]""",
            prefsToJson(files),
        )
    }
}
