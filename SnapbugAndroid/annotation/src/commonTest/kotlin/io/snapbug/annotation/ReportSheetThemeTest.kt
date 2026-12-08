package io.snapbug.annotation

import io.snapbug.tokens.SnapbugColors
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportSheetThemeTest {

    private fun argb(color: androidx.compose.ui.graphics.Color) = color.toArgb().toLong() and 0xFFFFFFFFL

    @Test
    fun dark_preset_is_the_graphite_sheet_from_the_tokens() {
        val dark = ReportSheetColors.Dark
        assertEquals(argb(SnapbugColors.accent), dark.accent)
        assertEquals(argb(SnapbugColors.onAccent), dark.onAccent)
        assertEquals(argb(SnapbugColors.surfaceContainer), dark.surface)
        assertEquals(argb(SnapbugColors.onSurface), dark.onSurface)
        assertEquals(argb(SnapbugColors.textSecondary), dark.mutedText)
        assertTrue(dark.isDark)
        assertEquals(ReportSheetTheme.Dark, ReportSheetTheme())
    }

    @Test
    fun light_preset_reads_well() {
        val light = ReportSheetColors.Light
        assertFalse(light.isDark)
        assertTrue(contrastRatio(light.onSurface, light.surface) >= 7.0)
        assertTrue(contrastRatio(light.mutedText, light.surface) >= 4.5)
        assertTrue(contrastRatio(light.onAccent, light.accent) >= 4.5)
        assertTrue(contrastRatio(light.accentText, light.surface) >= 4.5)
        assertTrue(contrastRatio(light.onDanger, light.danger) >= 4.5)
        assertTrue(contrastRatio(ReportSheetColors.Dark.onDanger, ReportSheetColors.Dark.danger) >= 4.5)
    }

    @Test
    fun contrast_math_matches_wcag() {
        assertEquals(21.0, contrastRatio(0xFF000000L, 0xFFFFFFFFL), 0.01)
        assertEquals(1.0, contrastRatio(0xFF8A74EEL, 0xFF8A74EEL), 0.0001)
        assertEquals(0.0, relativeLuminance(0xFF000000L), 0.0001)
        assertEquals(1.0, relativeLuminance(0xFFFFFFFFL), 0.0001)
        // #777777 on white is the textbook 4.48:1.
        assertEquals(4.48, contrastRatio(0xFF777777L, 0xFFFFFFFFL), 0.01)
    }

    @Test
    fun derived_on_accent_always_clears_aa() {
        val accents = listOf(
            0xFF8A74EEL, 0xFF0A84FFL, 0xFFFFD60AL, 0xFF34C759L, 0xFFFF3B30L, 0xFF000000L,
            0xFFFFFFFFL, 0xFF777777L, 0xFF808080L, 0xFF5E5CE6L, 0xFF00C7BEL, 0xFFFF9F0AL,
        )
        for (accent in accents) {
            for (dark in listOf(true, false)) {
                val colors = ReportSheetColors.fromAccent(accent, dark)
                assertEquals(accent, colors.accent)
                assertTrue(
                    contrastRatio(colors.onAccent, colors.accent) >= 4.5,
                    "onAccent on ${accent.toString(16)} is ${contrastRatio(colors.onAccent, colors.accent)}",
                )
                assertTrue(contrastRatio(colors.accentText, colors.surface) >= 4.5, "accentText of ${accent.toString(16)}")
            }
        }
        // Dark text on yellow, white on a deep blue.
        assertEquals(0xFF0A0B0DL, contentColorFor(0xFFFFD60AL))
        assertEquals(0xFFFFFFFFL, contentColorFor(0xFF1D3A8AL))
    }

    @Test
    fun accent_without_alpha_becomes_opaque() {
        assertEquals(0xFF0A84FFL, ReportSheetColors.Dark.withAccent(0x0A84FFL).accent)
    }

    @Test
    fun theme_picks_the_palette_by_mode() {
        assertEquals(ReportSheetColors.Dark, ReportSheetTheme.Dark.colors(systemInDarkMode = false))
        assertEquals(ReportSheetColors.Light, ReportSheetTheme.Light.colors(systemInDarkMode = true))
        assertEquals(ReportSheetColors.Dark, ReportSheetTheme.System.colors(systemInDarkMode = true))
        assertEquals(ReportSheetColors.Light, ReportSheetTheme.System.colors(systemInDarkMode = false))
        val custom = ReportSheetColors.fromAccent(0xFF0A84FFL)
        assertEquals(custom, ReportSheetTheme.custom(custom).colors(systemInDarkMode = false))
        val blue = ReportSheetTheme.fromAccent(0xFF0A84FFL, ReportSheetMode.SYSTEM)
        assertEquals(0xFF0A84FFL, blue.colors(true).accent)
        assertEquals(0xFF0A84FFL, blue.colors(false).accent)
        assertEquals(ReportSheetColors.Light.surface, blue.colors(false).surface)
    }

    @Test
    fun settings_parse_mode_and_accent() {
        assertNull(ReportSheetTheme.fromSettings(null, null))
        assertNull(ReportSheetTheme.fromSettings("purple", "not-a-color"))
        assertEquals(ReportSheetTheme.Light, ReportSheetTheme.fromSettings("light", null))
        assertEquals(ReportSheetTheme.Light, ReportSheetTheme.fromSettings(" LIGHT ", null))
        assertEquals(ReportSheetTheme.System, ReportSheetTheme.fromSettings("System", ""))
        assertEquals(ReportSheetTheme.Dark, ReportSheetTheme.fromSettings("dark", null))
        // Accent alone: dark sheet with that accent.
        assertEquals(ReportSheetTheme.fromAccent(0xFF0A84FFL), ReportSheetTheme.fromSettings(null, "#0A84FF"))
        assertEquals(ReportSheetTheme.fromAccent(0xFF0A84FFL), ReportSheetTheme.fromSettings(null, "0a84ff"))
        // Android hands android:value="#0A84FF" over as an Integer (ARGB, negative as an Int).
        assertEquals(
            ReportSheetTheme.fromAccent(0xFF0A84FFL, ReportSheetMode.LIGHT),
            ReportSheetTheme.fromSettings("light", 0xFF0A84FF.toInt()),
        )
        // Unknown mode with a valid accent: the accent still applies, on the default dark sheet.
        assertEquals(ReportSheetTheme.fromAccent(0xFFFF9F0AL), ReportSheetTheme.fromSettings("sepia", "#FF9F0A"))
    }

    @Test
    fun parse_color_formats() {
        assertEquals(0xFF8A74EEL, ReportSheetTheme.parseColor("#8A74EE"))
        assertEquals(0x808A74EEL, ReportSheetTheme.parseColor("#808A74EE"))
        assertNull(ReportSheetTheme.parseColor("#8A74E"))
        assertNull(ReportSheetTheme.parseColor("#GGGGGG"))
        assertNull(ReportSheetTheme.parseColor(""))
        assertNull(ReportSheetTheme.parseColor("-12345"))
        assertNull(ReportSheetTheme.parseColor("+12345"))
    }

    @Test
    fun editor_takes_the_accent_and_stays_graphite() {
        assertEquals(AnnotationColorScheme.dark(), ReportSheetTheme.Dark.editorColors())
        assertEquals(AnnotationColorScheme.dark(), ReportSheetTheme.Light.editorColors())
        val blue = ReportSheetTheme.fromAccent(0xFF0A84FFL).editorColors()
        assertEquals(0xFF0A84FFL, blue.ctaFill.toArgb().toLong() and 0xFFFFFFFFL)
        assertEquals(0xFF0A84FFL, blue.activeTool.toArgb().toLong() and 0xFFFFFFFFL)
        assertEquals(AnnotationColorScheme.dark().surface, blue.surface)
        // Ask AI takes the host accent too: one accent per screen.
        assertEquals(0xFF0A84FFL, blue.onAiAccent.toArgb().toLong() and 0xFFFFFFFFL)
    }
}
