package io.snapbug.recorder.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderCard
import io.snapbug.recorder.designsystem.RecorderStatusPill
import io.snapbug.recorder.designsystem.StatusTone
import io.snapbug.recorder.platform.CaptureLauncher
import io.snapbug.recorder.platform.PlatformKind
import io.snapbug.recorder.platform.platformKind
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onb_ios_how_body
import recorderapp.composeapp.generated.resources.onb_ios_how_title
import recorderapp.composeapp.generated.resources.onb_next
import recorderapp.composeapp.generated.resources.onb_perm_grant
import recorderapp.composeapp.generated.resources.onb_perm_granted
import recorderapp.composeapp.generated.resources.onb_perm_missing
import recorderapp.composeapp.generated.resources.onb_perm_notif_body
import recorderapp.composeapp.generated.resources.onb_perm_notif_title
import recorderapp.composeapp.generated.resources.onb_perm_overlay_body
import recorderapp.composeapp.generated.resources.onb_perm_overlay_title
import recorderapp.composeapp.generated.resources.onb_perm_title

@Composable
fun PermissionsStep(launcher: CaptureLauncher, onNext: () -> Unit, onBack: () -> Unit) {
    OnboardingScaffold(
        step = OnboardingStep.PERMISSIONS,
        onBack = onBack,
        bottom = {
            // Next is always enabled: permissions can be granted later from Home.
            RecorderButton(stringResource(Res.string.onb_next), onNext, Modifier.fillMaxWidth())
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                stringResource(Res.string.onb_perm_title),
                style = MaterialTheme.typography.headlineMedium,
                color = RecorderColors.onSurface,
            )
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (platformKind == PlatformKind.Android) {
                    PermissionCard(
                        title = stringResource(Res.string.onb_perm_overlay_title),
                        body = stringResource(Res.string.onb_perm_overlay_body),
                        granted = launcher.canDrawOverlays,
                        onGrant = launcher::requestOverlayPermission,
                    )
                } else {
                    RecorderCard(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(Res.string.onb_ios_how_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = RecorderColors.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(Res.string.onb_ios_how_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = RecorderColors.textSecondary,
                        )
                    }
                }
                PermissionCard(
                    title = stringResource(Res.string.onb_perm_notif_title),
                    body = stringResource(Res.string.onb_perm_notif_body),
                    granted = launcher.notificationsGranted,
                    onGrant = launcher::requestNotifications,
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(title: String, body: String, granted: Boolean, onGrant: () -> Unit) {
    RecorderCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = RecorderColors.onSurface,
                modifier = Modifier.weight(1f),
            )
            RecorderStatusPill(
                label = stringResource(if (granted) Res.string.onb_perm_granted else Res.string.onb_perm_missing),
                tone = if (granted) StatusTone.Ok else StatusTone.Neutral,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = RecorderColors.textSecondary)
        if (!granted) {
            Spacer(Modifier.height(16.dp))
            RecorderButton(
                text = stringResource(Res.string.onb_perm_grant),
                onClick = onGrant,
                style = RecorderButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
