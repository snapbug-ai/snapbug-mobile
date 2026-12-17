package io.snapbug.recorder.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onb_back

/** Shared frame: back button, 3-dot progress, content, bottom action. */
@Composable
internal fun OnboardingScaffold(
    step: OnboardingStep,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    bottom: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RecorderColors.surface)
            .systemBarsPadding()
            .padding(24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(96.dp)) {
                if (onBack != null) {
                    RecorderButton(
                        text = stringResource(Res.string.onb_back),
                        onClick = onBack,
                        style = RecorderButtonStyle.Text,
                    )
                }
            }
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnboardingStep.entries.forEach { s ->
                    Box(
                        Modifier.padding(horizontal = 4.dp).size(8.dp).background(
                            if (s == step) RecorderColors.accent else RecorderColors.outlineVariant,
                            CircleShape,
                        ),
                    )
                }
            }
            Spacer(Modifier.width(96.dp))
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(vertical = 24.dp)) { content() }
        bottom()
    }
}
