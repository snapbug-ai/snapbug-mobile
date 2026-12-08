package io.snapbug.recorder.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Recorder — consumer-приложение на product-light (navy-green). Базовые роли
// берутся из единого источника (design-tokens → RecorderColors, тема light).
// Material-специфичные роли, которых нет в палитре токенов (onXContainer,
// outline, errorContainer, inversePrimary), остаются локальными литералами.
// Dark-схема — navy/green (system dark + тёмные канвасы записи/аннотаций).
private val GreenPrimary = Color(0xFF006E2F)
private val GreenBright = Color(0xFF22C55E)
private val GreenLight = Color(0xFF4AE176)

private val DarkColorScheme = darkColorScheme(
    primary = GreenLight,
    onPrimary = Color(0xFF003919),
    primaryContainer = GreenBright,
    onPrimaryContainer = Color(0xFFEAF1FF),
    secondary = GreenLight,
    onSecondary = Color(0xFF003919),
    secondaryContainer = Color(0xFF12223A),
    onSecondaryContainer = Color(0xFFEAF1FF),
    tertiary = GreenLight,
    onTertiary = Color(0xFF003919),
    tertiaryContainer = Color(0xFF1A2A3E),
    onTertiaryContainer = Color(0xFFEAF1FF),
    background = Color(0xFF0D1C2E),
    onBackground = Color(0xFFEAF1FF),
    surface = Color(0xFF0D1C2E),
    onSurface = Color(0xFFEAF1FF),
    surfaceVariant = Color(0xFF243347),
    onSurfaceVariant = Color(0xFFBCCBB9),
    outline = Color(0xFF8A93A3),
    outlineVariant = Color(0xFF2E3D51),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFEAF1FF),
    inverseOnSurface = Color(0xFF0D1C2E),
    inversePrimary = GreenPrimary,
)

private val LightColorScheme = lightColorScheme(
    primary = GreenPrimary,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = GreenBright,
    onPrimaryContainer = Color(0xFF04210F),
    secondary = GreenPrimary,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = RecorderColors.secondary,
    onSecondaryContainer = RecorderColors.onSecondary,
    tertiary = GreenPrimary,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = GreenBright,
    onTertiaryContainer = Color(0xFF04210F),
    background = RecorderColors.surface,
    onBackground = RecorderColors.onSurface,
    surface = RecorderColors.surface,
    onSurface = RecorderColors.onSurface,
    surfaceVariant = RecorderColors.surfaceContainer,
    onSurfaceVariant = Color(0xFF3F4A5A),
    outline = Color(0xFF8A93A3),
    outlineVariant = RecorderColors.surfaceContainerHighest,
    error = RecorderColors.error,
    onError = RecorderColors.onError,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    inverseSurface = RecorderColors.onSurface,
    inverseOnSurface = RecorderColors.surface,
    inversePrimary = GreenBright,
)

@Composable
fun RecorderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = recorderTypography(),
        content = content,
    )
}
