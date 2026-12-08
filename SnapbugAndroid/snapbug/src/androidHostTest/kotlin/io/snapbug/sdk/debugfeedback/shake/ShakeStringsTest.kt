package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.sdk.debugfeedback.internal.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Строки оверлея живут в одном объекте `Strings` с хелпером `localized(en, ru)`,
 * поэтому разъехаться локали не могут структурно — но забыть русский перевод
 * (передать одну и ту же строку дважды) вполне можно. Тест это ловит.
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
