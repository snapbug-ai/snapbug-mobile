package io.snapbug.sdk.debugfeedback.shake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Настоящий Context в host-тесте не поднять (Robolectric в модуле нет), поэтому
 * проверяется то, что и сломалось: КОГДА спрашивается контекст. Захват в конструкторе
 * означал, что SDK навсегда выбирал in-memory-ветку, потому что `shake` строится
 * раньше, чем `init()` ставит applicationContext.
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
