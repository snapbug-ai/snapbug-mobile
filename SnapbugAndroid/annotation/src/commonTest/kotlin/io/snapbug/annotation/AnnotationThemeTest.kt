package io.snapbug.annotation

import io.snapbug.tokens.SnapbugColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * One accent per screen: Send is the single accent CTA; Ask AI must not be a second
 * colored accent.
 */
class AnnotationThemeTest {

    @Test
    fun send_cta_uses_the_single_accent() {
        val colors = AnnotationColorScheme()
        assertEquals(SnapbugColors.accent, colors.ctaFill)
        assertEquals(SnapbugColors.onAccent, colors.onCta)
    }

    @Test
    fun ask_ai_is_not_a_second_accent() {
        val colors = AnnotationColorScheme()
        assertNotEquals(colors.ctaFill, colors.aiAccent)
        assertEquals(SnapbugColors.surfaceContainerHighest, colors.aiAccent)
        assertEquals(SnapbugColors.primaryContainer, colors.onAiAccent)
    }
}
