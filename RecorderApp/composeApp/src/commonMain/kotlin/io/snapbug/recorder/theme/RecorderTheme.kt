package io.snapbug.recorder.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Single graphite scheme. Roles come from design-tokens (RecorderColors, dark theme);
// on-accent colors are local literals derived from the surface canon.
private val GraphiteScheme = darkColorScheme(
    primary = RecorderColors.accent,
    onPrimary = Color(0xFF0A0B0D),
    primaryContainer = RecorderColors.primaryContainer,
    onPrimaryContainer = Color(0xFF0A0B0D),
    secondary = RecorderColors.accent,
    onSecondary = Color(0xFF0A0B0D),
    secondaryContainer = RecorderColors.surfaceContainerHigh,
    onSecondaryContainer = RecorderColors.onSurface,
    tertiary = RecorderColors.accent,
    onTertiary = Color(0xFF0A0B0D),
    background = RecorderColors.surface,
    onBackground = RecorderColors.onSurface,
    surface = RecorderColors.surface,
    onSurface = RecorderColors.onSurface,
    surfaceVariant = RecorderColors.surfaceContainer,
    onSurfaceVariant = RecorderColors.textSecondary,
    surfaceContainerLowest = RecorderColors.surfaceContainerLowest,
    surfaceContainerLow = RecorderColors.surfaceContainerLow,
    surfaceContainer = RecorderColors.surfaceContainer,
    surfaceContainerHigh = RecorderColors.surfaceContainerHigh,
    surfaceContainerHighest = RecorderColors.surfaceContainerHighest,
    outline = RecorderColors.textTertiary,
    outlineVariant = RecorderColors.outlineVariant,
    error = RecorderColors.error,
    onError = Color(0xFF0A0B0D),
    // Containers stay neutral graphite; status color goes on the content, never a fill.
    errorContainer = RecorderColors.surfaceContainerHigh,
    onErrorContainer = RecorderColors.error,
    tertiaryContainer = RecorderColors.surfaceContainerHigh,
    onTertiaryContainer = RecorderColors.onTertiary,
    // Snackbar and other inverse surfaces: lightest graphite container, not M3's light default.
    inverseSurface = RecorderColors.surfaceContainerHighest,
    inverseOnSurface = RecorderColors.onSurface,
    inversePrimary = RecorderColors.accent,
)

@Composable
fun RecorderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = GraphiteScheme, typography = recorderTypography(), content = content)
}
