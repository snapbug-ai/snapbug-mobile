package io.snapbug.recorder.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.Font
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.inter_bold
import recorderapp.composeapp.generated.resources.inter_regular
import recorderapp.composeapp.generated.resources.inter_semibold
import recorderapp.composeapp.generated.resources.jetbrains_mono_bold
import recorderapp.composeapp.generated.resources.jetbrains_mono_regular
import recorderapp.composeapp.generated.resources.manrope_bold
import recorderapp.composeapp.generated.resources.manrope_extrabold
import recorderapp.composeapp.generated.resources.manrope_regular
import recorderapp.composeapp.generated.resources.space_grotesk_bold
import recorderapp.composeapp.generated.resources.space_grotesk_regular

/**
 * Brand font families for the Recorder app, mirroring the SnapbugDesktop design
 * system (see SnapbugTypography.kt). Resource fonts load asynchronously on
 * Skia/wasm targets, so the families must be built inside a @Composable.
 *
 * - Heading → Manrope
 * - Body / button → Inter
 * - Label → Space Grotesk (with an Inter fallback for Cyrillic; Space Grotesk
 *   ships no Cyrillic glyphs and Skia has no glyph-level fallback)
 * - Mono → JetBrains Mono
 */
@Composable
private fun manropeFamily() = FontFamily(
    Font(Res.font.manrope_regular, FontWeight.Normal),
    Font(Res.font.manrope_bold, FontWeight.Bold),
    Font(Res.font.manrope_extrabold, FontWeight.ExtraBold),
)

@Composable
private fun interFamily() = FontFamily(
    Font(Res.font.inter_regular, FontWeight.Normal),
    Font(Res.font.inter_semibold, FontWeight.SemiBold),
    Font(Res.font.inter_bold, FontWeight.Bold),
)

@Composable
private fun spaceGroteskFamily() = FontFamily(
    Font(Res.font.space_grotesk_regular, FontWeight.Normal),
    Font(Res.font.space_grotesk_bold, FontWeight.Bold),
    // Cyrillic fallback — keeps uppercase label text legible where Space Grotesk
    // has no glyphs. See [[kore-fonts-cyrillic]].
    Font(Res.font.inter_regular, FontWeight.Normal),
)

@Composable
private fun jetBrainsMonoFamily() = FontFamily(
    Font(Res.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(Res.font.jetbrains_mono_bold, FontWeight.Bold),
)

/**
 * Repaints the default Material [Typography] with the bundled brand families:
 * Manrope for display/headline/title-large, Inter for body/label/title text,
 * Space Grotesk for the small label slots.
 */
@Composable
fun recorderTypography(): Typography {
    val heading = manropeFamily()
    val body = interFamily()
    val label = spaceGroteskFamily()
    val base = Typography()

    fun TextStyle.withFamily(family: FontFamily) = copy(fontFamily = family)

    return base.copy(
        displayLarge = base.displayLarge.withFamily(heading),
        displayMedium = base.displayMedium.withFamily(heading),
        displaySmall = base.displaySmall.withFamily(heading),
        headlineLarge = base.headlineLarge.withFamily(heading),
        headlineMedium = base.headlineMedium.withFamily(heading),
        headlineSmall = base.headlineSmall.withFamily(heading),
        titleLarge = base.titleLarge.withFamily(heading),
        titleMedium = base.titleMedium.withFamily(body),
        titleSmall = base.titleSmall.withFamily(body),
        bodyLarge = base.bodyLarge.withFamily(body),
        bodyMedium = base.bodyMedium.withFamily(body),
        bodySmall = base.bodySmall.withFamily(body),
        labelLarge = base.labelLarge.withFamily(body),
        labelMedium = base.labelMedium.withFamily(label),
        labelSmall = base.labelSmall.withFamily(label),
    )
}

/** Mono brand family (JetBrains Mono) for code/monospace text. */
@Composable
fun recorderMonoFamily(): FontFamily = jetBrainsMonoFamily()
