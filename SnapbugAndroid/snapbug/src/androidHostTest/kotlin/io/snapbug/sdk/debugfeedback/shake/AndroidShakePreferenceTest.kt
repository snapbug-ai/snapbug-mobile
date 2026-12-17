package io.snapbug.sdk.debugfeedback.shake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A real Context cannot be brought up in a host test (no Robolectric in the module), so
 * the test checks exactly what broke: WHEN the context is asked for. Capturing it in the
 * constructor meant the SDK forever picked the in-memory branch, because `shake` is built
 * before `init()` sets applicationContext.
 */
class AndroidShakePreferenceTest {

    @Test
    fun `context is resolved on every call, never captured at construction`() {
        var asked = 0
        val preference = AndroidShakePreference(contextProvider = { asked++; null })
        assertEquals(0, asked, "конструктор не должен спрашивать контекст")

        preference.isEnabled()
        preference.setEnabled(false)
        preference.isEnabled()
        assertEquals(3, asked, "контекст обязан спрашиваться на каждом вызове")
    }

    @Test
    fun `without a context the toggle stays coherent within the process`() {
        val preference = AndroidShakePreference(contextProvider = { null })
        assertTrue(preference.isEnabled(), "дефолт при отсутствии записи — включено")

        preference.setEnabled(false)
        assertFalse(preference.isEnabled(), "запись без контекста обязана быть видна при чтении")
    }
}
