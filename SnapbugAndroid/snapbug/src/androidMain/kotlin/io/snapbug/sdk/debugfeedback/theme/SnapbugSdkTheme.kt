package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import io.snapbug.tokens.SnapbugColors

/**
 * Material3 ColorScheme on Snapbug graphite tokens ([SnapbugColors], theme `dark`).
 * The SDK overlay is always dark, even inside a light host app — see
 * docs/superpowers/specs/2026-11-20-graphite-design-system-design.md "Decisions" #2.
 * primary maps to accent (#8A74EE), not [SnapbugColors.primary] (a neutral surface tone).
 * Video canvases pin their own dark background locally (see package `video`).
 *
 * onPrimaryContainer: primaryContainer (#B2A5F5) is a light-purple chip, so text on it
 * needs a dark ink, not `accent` — accent-on-#B2A5F5 is ~1.6:1 (fails WCAG AA). `surface`
 * (near-black) on #B2A5F5 is ~9:1.
 */
fun snapbugSdkColorScheme(): ColorScheme = darkColorScheme(
    primary = SnapbugColors.accent,
    onPrimary = SnapbugColors.onAccent,
    primaryContainer = SnapbugColors.primaryContainer,
    onPrimaryContainer = SnapbugColors.surface,
    secondary = SnapbugColors.secondary,
    onSecondary = SnapbugColors.onSecondary,
    secondaryContainer = SnapbugColors.secondaryContainer,
    onSecondaryContainer = SnapbugColors.onSurface,
    tertiary = SnapbugColors.tertiary,
    onTertiary = SnapbugColors.onTertiary,
    background = SnapbugColors.surface,
    onBackground = SnapbugColors.onSurface,
    surface = SnapbugColors.surface,
    onSurface = SnapbugColors.onSurface,
    surfaceVariant = SnapbugColors.surfaceContainerHigh,
    onSurfaceVariant = SnapbugColors.textSecondary,
    surfaceContainerLowest = SnapbugColors.surfaceContainerLowest,
    surfaceContainerLow = SnapbugColors.surfaceContainerLow,
    surfaceContainer = SnapbugColors.surfaceContainer,
    surfaceContainerHigh = SnapbugColors.surfaceContainerHigh,
    surfaceContainerHighest = SnapbugColors.surfaceContainerHighest,
    surfaceTint = SnapbugColors.accent,
    outline = SnapbugColors.outlineVariant,
    outlineVariant = SnapbugColors.outlineVariant,
    error = SnapbugColors.error,
    onError = SnapbugColors.onError,
)

/** The single theme wrapper for all SDK screens. */
@Composable
fun SnapbugSdkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = snapbugSdkColorScheme(),
        typography = snapbugSdkTypography(),
        shapes = snapbugSdkShapes,
        content = content,
    )
}
