package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.snapbug.sdk.R

/**
 * Snapbug brand font for the on-device SDK UI (bubble menu + Issues screens),
 * following the design-tokens typography (`design-tokens/tokens/`).
 *
 * - One family (Geist) for all text roles — its `cyrillic`/`cyrillic-ext` subsets cover
 *   Russian labels natively, no Inter fallback needed (see `fonts-LICENSE-Geist.txt`).
 * - Mono → Geist Mono.
 *
 * Fonts are bundled Android resources (res/font, addressed via R.font.*); minSdk 23 → static
 * TTFs, not the variable font. Bold (700) is bundled too — `heading`-role text elsewhere in
 * the SDK sets FontWeight.Bold explicitly, and without a matching static weight Compose
 * synthesizes a faux-bold instead of rendering Geist's real Bold glyphs.
 */
private val GeistFamily = FontFamily(
    Font(R.font.geist_light, FontWeight.Light),
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
)

/** Mono brand family (Geist Mono) for code/monospace text. */
val SnapbugSdkMonoFamily = FontFamily(
    Font(R.font.geist_mono_regular, FontWeight.Normal),
    Font(R.font.geist_mono_medium, FontWeight.Medium),
)

/**
 * Repaints the default Material [Typography] with the bundled Geist family across all
 * display/headline/title/body/label slots.
 */
@Composable
fun snapbugSdkTypography(): Typography {
    val geist = GeistFamily
    val base = Typography()

    fun TextStyle.withFamily(family: FontFamily) = copy(fontFamily = family)

    return base.copy(
        displayLarge = base.displayLarge.withFamily(geist),
        displayMedium = base.displayMedium.withFamily(geist),
        displaySmall = base.displaySmall.withFamily(geist),
        headlineLarge = base.headlineLarge.withFamily(geist),
        headlineMedium = base.headlineMedium.withFamily(geist),
        headlineSmall = base.headlineSmall.withFamily(geist),
        titleLarge = base.titleLarge.withFamily(geist),
        titleMedium = base.titleMedium.withFamily(geist),
        titleSmall = base.titleSmall.withFamily(geist),
        bodyLarge = base.bodyLarge.withFamily(geist),
        bodyMedium = base.bodyMedium.withFamily(geist),
        bodySmall = base.bodySmall.withFamily(geist),
        labelLarge = base.labelLarge.withFamily(geist),
        labelMedium = base.labelMedium.withFamily(geist),
        labelSmall = base.labelSmall.withFamily(geist),
    ).withSnapbugMetrics()
}
