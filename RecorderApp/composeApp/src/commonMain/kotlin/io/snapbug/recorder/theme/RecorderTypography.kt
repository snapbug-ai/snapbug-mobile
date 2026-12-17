package io.snapbug.recorder.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.Font
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.geist_bold
import recorderapp.composeapp.generated.resources.geist_medium
import recorderapp.composeapp.generated.resources.geist_mono_regular
import recorderapp.composeapp.generated.resources.geist_regular
import recorderapp.composeapp.generated.resources.geist_semibold

// Resource fonts load asynchronously on Skia/wasm, so families are built inside a @Composable.
@Composable
private fun geistFamily() = FontFamily(
    Font(Res.font.geist_regular, FontWeight.Normal),
    Font(Res.font.geist_medium, FontWeight.Medium),
    Font(Res.font.geist_semibold, FontWeight.SemiBold),
    Font(Res.font.geist_bold, FontWeight.Bold),
)

@Composable
fun recorderTypography(): Typography {
    val geist = geistFamily()
    val base = Typography()
    fun TextStyle.g(weight: FontWeight? = null) =
        copy(fontFamily = geist, fontWeight = weight ?: fontWeight)
    return base.copy(
        displayLarge = base.displayLarge.g(FontWeight.SemiBold),
        displayMedium = base.displayMedium.g(FontWeight.SemiBold),
        displaySmall = base.displaySmall.g(FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.g(FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.g(FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.g(FontWeight.SemiBold),
        titleLarge = base.titleLarge.g(FontWeight.SemiBold),
        titleMedium = base.titleMedium.g(FontWeight.Medium),
        titleSmall = base.titleSmall.g(FontWeight.Medium),
        bodyLarge = base.bodyLarge.g(),
        bodyMedium = base.bodyMedium.g(),
        bodySmall = base.bodySmall.g(),
        labelLarge = base.labelLarge.g(FontWeight.Medium),
        labelMedium = base.labelMedium.g(FontWeight.Medium),
        labelSmall = base.labelSmall.g(FontWeight.Medium),
    )
}

@Composable
fun recorderMonoFamily(): FontFamily = FontFamily(Font(Res.font.geist_mono_regular, FontWeight.Normal))
