package io.snapbug.tokens

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `SnapbugColors` is the dark (graphite) palette Android/the inspector moved to in the graphite redesign.
 * `SnapbugLightColors` is the previous light navy-green palette, pinned for iOS per the owner's
 * 2026-11-20 decision not to redesign iOS yet — see `SnapbugAndroid/snapbug/src/iosMain/
 * .../internal/Palette.ios.kt`. This guards against either palette silently flipping theme.
 */
class SnapbugColorTokensTest {

    private fun relativeLuminance(color: Color): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    @Test
    fun snapbugColors_surface_is_dark() {
        assertTrue(
            relativeLuminance(SnapbugColors.surface) < 0.1f,
            "SnapbugColors.surface should be dark (graphite) for Android/the inspector",
        )
    }

    @Test
    fun snapbugLightColors_surface_is_light() {
        assertTrue(
            relativeLuminance(SnapbugLightColors.surface) > 0.8f,
            "SnapbugLightColors.surface should stay light (navy-green) for iOS",
        )
    }
}
