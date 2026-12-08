package io.snapbug.annotation

import io.snapbug.tokens.SnapbugColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Graphite «one accent per screen»: Send is the single accent CTA; Ask AI must not be a
 * second colored accent (it was a separate brand-purple #6C63FF pill next to a green Send
 * gradient before the graphite redesign). See docs/superpowers/specs/2026-11-20-graphite-design-system-design.md.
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
