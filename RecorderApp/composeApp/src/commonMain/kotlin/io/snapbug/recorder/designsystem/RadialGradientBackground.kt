package io.snapbug.recorder.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Radial gradient background for cards, banners, and sections.
 *
 * Creates a subtle glow effect from the center, using Snapbug brand colors.
 * Works on both light and dark themes.
 */
@Composable
fun Modifier.snapbugRadialBackground(
    centerColor: Color = Color(0xFF006E2F),
    edgeColor: Color = Color.Unspecified,
    centerAlpha: Float = Float.NaN,
    edgeAlpha: Float = 0f,
    center: Offset = Offset(0.5f, 0.5f),
    radius: Float = 0.9f,
): Modifier {
    val isDark = isSystemInDarkTheme()

    val resolvedCenterAlpha = if (centerAlpha.isNaN()) {
        if (isDark) 0.25f else 0.15f
    } else centerAlpha

    val resolvedEdge = if (edgeColor == Color.Unspecified) {
        if (isDark) Color(0xFF0D1C2E) else Color(0xFFF8F9FF)
    } else edgeColor

    return this.background(
        Brush.radialGradient(
            colors = listOf(
                centerColor.copy(alpha = resolvedCenterAlpha),
                resolvedEdge.copy(alpha = edgeAlpha),
            ),
            center = center,
            radius = radius,
        ),
    )
}

/**
 * Mesh gradient background for full-screen or section backgrounds.
 * More complex than radial — uses the mesh gradient system for rich,
 * multi-color backgrounds.
 */
@Composable
fun Modifier.snapbugMeshBackground(): Modifier {
    val isDark = isSystemInDarkTheme()

    val dark = if (isDark) Color(0xFF0D1C2E) else Color(0xFFF0F2FF)
    val green = if (isDark) Color(0xFF003D1A) else Color(0xFFE8F5E9)
    val indigo = if (isDark) Color(0xFF1A1045) else Color(0xFFEDE7F6)

    return this.meshGradient(
        points = listOf(
            listOf(
                Offset(0f, 0f) to dark,
                Offset(.5f, 0f) to dark,
                Offset(1f, 0f) to dark,
            ),
            listOf(
                Offset(0f, .4f) to green,
                Offset(.5f, .5f) to indigo,
                Offset(1f, .4f) to green,
            ),
            listOf(
                Offset(0f, 1f) to dark,
                Offset(.5f, 1f) to dark,
                Offset(1f, 1f) to dark,
            ),
        ),
        resolutionX = 32,
    )
}
