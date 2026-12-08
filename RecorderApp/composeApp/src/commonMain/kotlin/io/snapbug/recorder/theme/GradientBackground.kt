package io.snapbug.recorder.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Composable
fun Modifier.snapbugGradientBackground(): Modifier {
    val isDark = isSystemInDarkTheme()
    return if (isDark) {
        this.background(
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF006E2F).copy(alpha = 0.15f),
                    0.5f to Color(0xFF4B41E1).copy(alpha = 0.08f),
                    1.0f to Color(0xFF0D1C2E),
                ),
            )
        )
    } else {
        this.background(
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF006E2F).copy(alpha = 0.12f),
                    0.4f to Color(0xFF22C55E).copy(alpha = 0.08f),
                    0.7f to Color(0xFF4B41E1).copy(alpha = 0.06f),
                    1.0f to MaterialTheme.colorScheme.background,
                ),
            )
        )
    }
}
