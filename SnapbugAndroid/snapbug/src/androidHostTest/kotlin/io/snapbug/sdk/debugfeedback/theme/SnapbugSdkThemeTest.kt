package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.ui.graphics.luminance
import io.snapbug.tokens.SnapbugColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Snapbug graphite: SDK color scheme is dark, not the old product-light navy-green.
 * See docs/superpowers/specs/2026-11-20-graphite-design-system-design.md.
 */
class SnapbugSdkThemeTest {

    @Test
    fun primary_is_accent() {
        val scheme = snapbugSdkColorScheme()
        assertEquals(SnapbugColors.accent, scheme.primary)
        assertEquals(SnapbugColors.onAccent, scheme.onPrimary)
    }

    @Test
    fun background_is_graphite_surface() {
        val scheme = snapbugSdkColorScheme()
        assertEquals(SnapbugColors.surface, scheme.background)
        assertEquals(SnapbugColors.surface, scheme.surface)
        assertEquals(SnapbugColors.onSurface, scheme.onSurface)
    }

    @Test
    fun surface_is_dark() {
        val scheme = snapbugSdkColorScheme()
        assertTrue(scheme.surface.luminance() < 0.1f, "surface must be dark graphite, was luminance=${scheme.surface.luminance()}")
    }

    @Test
    fun text_roles_map_to_new_tokens() {
        val scheme = snapbugSdkColorScheme()
        assertEquals(SnapbugColors.textSecondary, scheme.onSurfaceVariant)
        assertEquals(SnapbugColors.outlineVariant, scheme.outline)
    }

    @Test
    fun error_role_preserved() {
        val scheme = snapbugSdkColorScheme()
        assertEquals(SnapbugColors.error, scheme.error)
        assertEquals(SnapbugColors.onError, scheme.onError)
    }
}
