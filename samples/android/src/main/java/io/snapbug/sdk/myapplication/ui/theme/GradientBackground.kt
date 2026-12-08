package io.snapbug.sdk.myapplication.ui.theme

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
        this.background(MaterialTheme.colorScheme.background)
    } else {
        this.background(
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFF006E2F).copy(alpha = 0.08f),
                    Color(0xFF22C55E).copy(alpha = 0.05f),
                    Color(0xFFF8F9FF),
                ),
            )
        )
    }
}
