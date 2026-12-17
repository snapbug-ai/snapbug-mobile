package io.snapbug.recorder.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onb_intro_point_capture
import recorderapp.composeapp.generated.resources.onb_intro_point_mark
import recorderapp.composeapp.generated.resources.onb_intro_point_send
import recorderapp.composeapp.generated.resources.onb_intro_title
import recorderapp.composeapp.generated.resources.onb_next

@Composable
fun IntroStep(onNext: () -> Unit) {
    OnboardingScaffold(
        step = OnboardingStep.INTRO,
        onBack = null,
        bottom = {
            RecorderButton(stringResource(Res.string.onb_next), onNext, Modifier.fillMaxWidth())
        },
    ) {
        Text(
            stringResource(Res.string.onb_intro_title),
            style = MaterialTheme.typography.headlineMedium,
            color = RecorderColors.onSurface,
        )
        Spacer(Modifier.height(32.dp))
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            IntroPoint(Icons.Outlined.Videocam, Res.string.onb_intro_point_capture)
            IntroPoint(Icons.Outlined.Edit, Res.string.onb_intro_point_mark)
            IntroPoint(Icons.Outlined.Computer, Res.string.onb_intro_point_send)
        }
    }
}

@Composable
private fun IntroPoint(icon: ImageVector, text: StringResource) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = RecorderColors.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = RecorderColors.onSurface)
    }
}
