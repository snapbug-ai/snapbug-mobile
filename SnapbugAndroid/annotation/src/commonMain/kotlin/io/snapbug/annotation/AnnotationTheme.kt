package io.snapbug.annotation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.snapbug.tokens.SnapbugColors
import io.snapbug.tokens.SnapbugLightColors

/**
 * Snapbug graphite color scheme for the annotation screen. One accent per screen
 * (`accent` #8A74EE): Send is the single Primary CTA, Ask AI is a Ghost pill tinted
 * `primaryContainer` so it never competes with Send as a second accent. Values come
 * from the generated [SnapbugColors] tokens (theme `dark`).
 *
 * This is the *default* — used by the Android SDK's own annotation screen, which is
 * always dark regardless of host app theme. RecorderApp and the iOS SDK stay on the
 * pre-graphite light look ([light]); pass that scheme explicitly at the call site,
 * see [AnnotationTheme].
 */
data class AnnotationColorScheme(
    val background: Color = SnapbugColors.surface,
    val surface: Color = SnapbugColors.surfaceContainerLowest,
    val surfaceVariant: Color = SnapbugColors.surfaceContainer,
    val outline: Color = SnapbugColors.outlineVariant,
    val divider: Color = SnapbugColors.outlineVariant,
    val activeTool: Color = SnapbugColors.accent,
    val onActiveTool: Color = SnapbugColors.onAccent,
    val selectionHighlight: Color = SnapbugColors.statusSentContainer,
    val onSurface: Color = SnapbugColors.onSurface,
    val onSurfaceVariant: Color = SnapbugColors.textSecondary,
    val accent: Color = SnapbugColors.accent,
    val error: Color = SnapbugColors.error,
    val textLabelBg: Color = SnapbugColors.surface.copy(alpha = 0.8f),
    val colorPickerBorder: Color = SnapbugColors.onSurface,
    val colorPickerBorderInactive: Color = SnapbugColors.outlineVariant,
    /** Send pill fill (`.btn-primary`) — flat accent, no gradient; the one accent per screen. */
    val ctaFill: Color = SnapbugColors.accent,
    val onCta: Color = SnapbugColors.onAccent,
    /** Ask AI ghost pill (`.btn-ghost`) — neutral fill, icon/label tinted `primaryContainer`. */
    val aiAccent: Color = SnapbugColors.surfaceContainerHighest,
    val onAiAccent: Color = SnapbugColors.primaryContainer,
) {
    companion object {
        /** Current graphite look — Android SDK default. */
        fun dark(): AnnotationColorScheme = AnnotationColorScheme()

        /**
         * Pre-graphite Recorder look (commit a63e48ab0): light surface, white cards,
         * deep-green accent. The old scheme had a 4-stop vertical CTA gradient
         * (`ctaGradient`); that field no longer exists on this data class (Send is now
         * a flat [ctaFill] everywhere), so it collapses here to a solid fill of
         * [SnapbugLightColors.accent] (#006E2F), the gradient's darkest/anchor stop —
         * same green already used as `accent`/`onCta` contrast elsewhere in the light
         * palette. The brand-purple AI pill (#6C63FF) is reproduced as-is; it predates
         * `SnapbugAccentTokens` and isn't in the generated light token set.
         */
        fun light(): AnnotationColorScheme = AnnotationColorScheme(
            background = SnapbugLightColors.surface,
            surface = SnapbugLightColors.surfaceContainerLowest,
            surfaceVariant = SnapbugLightColors.surfaceContainer,
            outline = SnapbugLightColors.outlineVariant,
            divider = SnapbugLightColors.outlineVariant,
            activeTool = SnapbugLightColors.accent,
            onActiveTool = SnapbugLightColors.onAccent,
            selectionHighlight = SnapbugLightColors.statusSentContainer,
            onSurface = SnapbugLightColors.onSurface,
            onSurfaceVariant = SnapbugLightColors.onSurface.copy(alpha = 0.6f),
            accent = SnapbugLightColors.accent,
            error = SnapbugLightColors.error,
            textLabelBg = Color(0xCC0D1C2E),
            colorPickerBorder = SnapbugLightColors.onSurface,
            colorPickerBorderInactive = SnapbugLightColors.outlineVariant,
            ctaFill = SnapbugLightColors.accent,
            onCta = SnapbugLightColors.onAccent,
            aiAccent = Color(0xFF6C63FF),
            onAiAccent = Color.White,
        )
    }
}

internal val LocalAnnotationColors = staticCompositionLocalOf { AnnotationColorScheme.dark() }

object AnnotationTheme {
    val colors: AnnotationColorScheme
        @Composable get() = LocalAnnotationColors.current
}

@Composable
fun AnnotationTheme(
    colors: AnnotationColorScheme = AnnotationColorScheme.dark(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAnnotationColors provides colors) {
        content()
    }
}
