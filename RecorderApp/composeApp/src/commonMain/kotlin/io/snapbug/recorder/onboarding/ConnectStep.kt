package io.snapbug.recorder.onboarding

import io.snapbug.recorder.desktop.NoDesktopYetLink
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.connection.RoomCodeInput
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderCard
import io.snapbug.recorder.theme.RecorderColors
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onb_connect_body
import recorderapp.composeapp.generated.resources.onb_connect_title
import recorderapp.composeapp.generated.resources.onb_done
import recorderapp.composeapp.generated.resources.onb_skip

@Composable
fun ConnectStep(
    connectionState: DesktopConnectionState,
    onConnect: (ConnectionInfo) -> Unit,
    onDisconnect: () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    OnboardingScaffold(
        step = OnboardingStep.CONNECT,
        onBack = onBack,
        bottom = {
            if (connectionState is DesktopConnectionState.Connected) {
                RecorderButton(stringResource(Res.string.onb_done), onDone, Modifier.fillMaxWidth())
            } else {
                RecorderButton(
                    stringResource(Res.string.onb_skip),
                    onDone,
                    Modifier.fillMaxWidth(),
                    style = RecorderButtonStyle.Text,
                )
            }
        },
    ) {
        Text(
            stringResource(Res.string.onb_connect_title),
            style = MaterialTheme.typography.headlineMedium,
            color = RecorderColors.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(Res.string.onb_connect_body),
            style = MaterialTheme.typography.bodyMedium,
            color = RecorderColors.textSecondary,
        )
        Spacer(Modifier.height(24.dp))
        RecorderCard(Modifier.fillMaxWidth()) {
            RoomCodeInput(connectionState, onConnect, onDisconnect, horizontalPadding = 0.dp)
        }
        NoDesktopYetLink()
    }
}
