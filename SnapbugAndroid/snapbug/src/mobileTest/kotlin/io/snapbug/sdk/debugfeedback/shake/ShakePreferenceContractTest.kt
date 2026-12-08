package io.snapbug.sdk.debugfeedback.shake

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Контракт хранилища тоггла. Реальные SharedPreferences / NSUserDefaults здесь
 * не поднимаются — проверяется in-memory реализация, которая в Task 4 служит
 * тест-швом для контроллера. Смысл теста: дефолт «включено» и то, что
 * выключение действительно запоминается.
 */
class ShakePreferenceContractTest {

    @Test
    fun `defaults to enabled when nothing was ever stored`() {
        assertTrue(InMemoryShakePreference().isEnabled())
    }

    @Test
    fun `remembers an explicit disable`() {
        val preference = InMemoryShakePreference()
        preference.setEnabled(false)
        assertFalse(preference.isEnabled())
    }

    @Test
    fun `remembers an explicit re-enable`() {
        val preference = InMemoryShakePreference(initial = false)
        preference.setEnabled(true)
        assertTrue(preference.isEnabled())
    }
}
