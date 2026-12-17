package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.sdk.debugfeedback.internal.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Overlay strings live in a single `Strings` object with a `localized(en, ru)` helper,
 * so the locales can't drift apart structurally — but forgetting the Russian translation
 * (passing the same string twice) is quite possible. This test catches that.
 */
class ShakeStringsTest {

    private fun <T> withLocale(russian: Boolean, block: () -> T): T {
        Strings.forceRussianForTests = russian
        try {
            return block()
        } finally {
            Strings.forceRussianForTests = null
        }
    }

    @Test
    fun `every new shake string differs between locales`() {
        val english = withLocale(russian = false) {
            listOf(
                Strings.menuShakeOn,
                Strings.menuShakeOff,
                Strings.overlayHiddenShakeHint,
                Strings.overlayHiddenShortcutHint,
                Strings.overlayHiddenNoRecoveryHint,
            )
        }
        val russian = withLocale(russian = true) {
            listOf(
                Strings.menuShakeOn,
                Strings.menuShakeOff,
                Strings.overlayHiddenShakeHint,
                Strings.overlayHiddenShortcutHint,
                Strings.overlayHiddenNoRecoveryHint,
            )
        }

        assertEquals(english.size, russian.size)
        english.zip(russian).forEach { (en, ru) ->
            assertTrue(en.isNotBlank(), "английская строка пустая")
            assertTrue(ru.isNotBlank(), "русская строка пустая")
            assertNotEquals(en, ru, "русский перевод не заполнен: '$en'")
        }
    }

    @Test
    fun `the two toggle labels are distinguishable`() {
        withLocale(russian = true) {
            assertNotEquals(Strings.menuShakeOn, Strings.menuShakeOff)
        }
    }
}
