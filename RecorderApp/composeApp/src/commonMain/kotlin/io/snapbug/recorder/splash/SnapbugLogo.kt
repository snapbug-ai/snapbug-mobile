package io.snapbug.recorder.splash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.splash_snapbug

/**
 * Snapbug logo: accent bug icon + "Snapbug" text.
 * Reusable across splash, home, and other screens.
 */
@Composable
fun SnapbugLogo(
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
    fontSize: Int = 28,
    showSubtitle: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            drawBugIcon(RecorderColors.accent)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(Res.string.splash_snapbug),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = fontSize.sp,
        )
    }
}
