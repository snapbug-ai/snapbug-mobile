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
 * This is the default, used by the Android SDK's annotation screen regardless of the host
 * app theme. RecorderApp and the iOS SDK use [light]; pass it explicitly to [AnnotationTheme].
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
        /** Graphite — Android SDK default. */
        fun dark(): AnnotationColorScheme = AnnotationColorScheme()

        /**
         * Light look (RecorderApp, iOS SDK): light surface, white cards, deep-green accent.
         * The purple AI pill (#6C63FF) is not part of the generated light token set.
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
