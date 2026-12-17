package io.snapbug.sdk.debugfeedback.shake

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Contract of the toggle store. Real SharedPreferences / NSUserDefaults aren't used; this checks
 * the in-memory implementation that serves as the controller's test seam: the default is "on",
 * and turning it off is actually remembered.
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
