package io.snapbug.recorder.home

import io.snapbug.recorder.desktop.NoDesktopYetLink
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.snapbug.recorder.connection.ConnectionIndicator
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.connection.RoomCodeInput
import io.snapbug.recorder.connection.toConnectionIndicator
import io.snapbug.recorder.connection.tone
import io.snapbug.recorder.cta.CtaBanner
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderCard
import io.snapbug.recorder.designsystem.RecorderRadii
import io.snapbug.recorder.designsystem.RecorderStatusPill
import io.snapbug.recorder.platform.PlatformKind
import io.snapbug.recorder.platform.platformKind
import io.snapbug.recorder.platform.rememberCaptureLauncher
import io.snapbug.recorder.platform.rememberLatestScreenshotPicker
import io.snapbug.recorder.splash.drawBugIcon
import io.snapbug.recorder.theme.RecorderColors
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.connection_error
import recorderapp.composeapp.generated.resources.connection_offline
import recorderapp.composeapp.generated.resources.home_connecting_enter_code
import recorderapp.composeapp.generated.resources.home_connect_desktop
import recorderapp.composeapp.generated.resources.home_body_android
import recorderapp.composeapp.generated.resources.home_body_ios
import recorderapp.composeapp.generated.resources.home_hint_overlay_permission
import recorderapp.composeapp.generated.resources.home_app_access_body
import recorderapp.composeapp.generated.resources.home_app_access_button
import recorderapp.composeapp.generated.resources.home_app_access_title
import recorderapp.composeapp.generated.resources.home_latest_screenshot
import recorderapp.composeapp.generated.resources.home_no_screenshot
import recorderapp.composeapp.generated.resources.home_photos_denied
import recorderapp.composeapp.generated.resources.home_recording_fallback
import recorderapp.composeapp.generated.resources.home_reports
import recorderapp.composeapp.generated.resources.home_sign_in
import recorderapp.composeapp.generated.resources.home_start_bubble
import recorderapp.composeapp.generated.resources.home_stop_bubble
import recorderapp.composeapp.generated.resources.home_start_recording
import recorderapp.composeapp.generated.resources.home_title
import recorderapp.composeapp.generated.resources.login_sign_out
import recorderapp.composeapp.generated.resources.login_signed_in_as
import recorderapp.composeapp.generated.resources.room_code_connected_p2p
import recorderapp.composeapp.generated.resources.room_code_connected_relay
import recorderapp.composeapp.generated.resources.room_code_connecting

@Composable
fun HomeScreen(
    onImagePicked: (ImageBitmap, ByteArray) -> Unit,
    onOpenIssues: (() -> Unit)?,
    showCtaBanner: Boolean,
    connectionState: DesktopConnectionState,
    onConnect: (ConnectionInfo) -> Unit,
    onDisconnect: () -> Unit,
    signedInLabel: String?,
    onSignOut: () -> Unit,
    onSignIn: (() -> Unit)?,
    onMessage: (String) -> Unit,
) {
    val launcher = rememberCaptureLauncher()
    val noScreenshot = stringResource(Res.string.home_no_screenshot)
    val photosDenied = stringResource(Res.string.home_photos_denied)
    val recordingFallback = stringResource(Res.string.home_recording_fallback)
    val latestScreenshot = rememberLatestScreenshotPicker(
        onPicked = onImagePicked,
        onEmpty = { onMessage(noScreenshot) },
        onDenied = { onMessage(photosDenied) },
    )
    var showConnectDialog by remember { mutableStateOf(false) }
    val isAndroid = platformKind == PlatformKind.Android

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val indicator = connectionState.toConnectionIndicator()
        val badgeLabel = when (indicator) {
            ConnectionIndicator.CONNECTED_P2P -> stringResource(Res.string.room_code_connected_p2p)
            ConnectionIndicator.CONNECTED_RELAY -> stringResource(Res.string.room_code_connected_relay)
            ConnectionIndicator.CONNECTING -> stringResource(Res.string.room_code_connecting)
            ConnectionIndicator.OFFLINE -> stringResource(Res.string.connection_offline)
            ConnectionIndicator.ERROR -> stringResource(Res.string.connection_error)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Icon only: SnapbugLogo carries its own wordmark, the title below says "Snapbug Recorder".
            Canvas(Modifier.size(24.dp)) { drawBugIcon(RecorderColors.accent) }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Snapbug Recorder",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        RecorderCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(Res.string.home_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(if (isAndroid) Res.string.home_body_android else Res.string.home_body_ios),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            RecorderButton(
                text = stringResource(
                    when {
                        !isAndroid -> Res.string.home_start_recording
                        launcher.isRunning -> Res.string.home_stop_bubble
                        else -> Res.string.home_start_bubble
                    },
                ),
                onClick = {
                    if (launcher.isRunning) launcher.stop() else if (!launcher.launch()) onMessage(recordingFallback)
                },
                icon = if (isAndroid) Icons.Default.BubbleChart else Icons.Default.FiberManualRecord,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isAndroid && !launcher.canDrawOverlays) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(Res.string.home_hint_overlay_permission),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Without usage access a report can't say which app it shows, so the desktop can't find its project.
        if (!launcher.canNameCapturedApp) {
            RecorderCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(Res.string.home_app_access_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.home_app_access_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                RecorderButton(
                    text = stringResource(Res.string.home_app_access_button),
                    onClick = launcher::requestCapturedAppAccess,
                    style = RecorderButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (latestScreenshot != null) {
            RecorderButton(
                text = stringResource(Res.string.home_latest_screenshot),
                onClick = latestScreenshot,
                style = RecorderButtonStyle.Secondary,
                icon = Icons.Outlined.Image,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (onOpenIssues != null) {
            RecorderCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenIssues) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(Res.string.home_reports),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Already connected to the desktop, so no point promoting it: reports already go to Snapbug.
        if (showCtaBanner && connectionState !is DesktopConnectionState.Connected) {
            CtaBanner()
        }

        // Below the actions, not in the header: a long status ("Connected — P2P (WebRTC)") squeezed the title.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            RecorderStatusPill(
                label = badgeLabel,
                tone = indicator.tone(),
                onClick = { showConnectDialog = true },
            )
            // Spell out the way to the connect dialog instead of relying on the pill being tappable.
            // A stuck "Connecting…" (e.g. the room's desktop is gone) gets it too, but only after a
            // grace period so a normal connect does not flash it.
            var connectingTooLong by remember { mutableStateOf(false) }
            LaunchedEffect(indicator) {
                connectingTooLong = false
                if (indicator == ConnectionIndicator.CONNECTING) {
                    delay(CONNECTING_HINT_DELAY_MS)
                    connectingTooLong = true
                }
            }
            when {
                indicator == ConnectionIndicator.OFFLINE || indicator == ConnectionIndicator.ERROR -> RecorderButton(
                    text = stringResource(Res.string.home_connect_desktop),
                    onClick = { showConnectDialog = true },
                    style = RecorderButtonStyle.Text,
                )
                indicator == ConnectionIndicator.CONNECTING && connectingTooLong -> RecorderButton(
                    text = stringResource(Res.string.home_connecting_enter_code),
                    onClick = { showConnectDialog = true },
                    style = RecorderButtonStyle.Text,
                )
            }
        }

        if (signedInLabel != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.login_signed_in_as, signedInLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RecorderButton(
                    text = stringResource(Res.string.login_sign_out),
                    onClick = onSignOut,
                    style = RecorderButtonStyle.Text,
                )
            }
        } else if (onSignIn != null) {
            // Sign-in is optional (Google only), never a wall.
            RecorderButton(
                text = stringResource(Res.string.home_sign_in),
                onClick = onSignIn,
                style = RecorderButtonStyle.Text,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showConnectDialog) {
        // Auto-dismiss only when a pairing lands while the dialog is open. Opened on an
        // already connected session it must stay up: that is where Disconnect and a new
        // room code live.
        var wasConnected by remember { mutableStateOf(connectionState is DesktopConnectionState.Connected) }
        LaunchedEffect(connectionState) {
            val connected = connectionState is DesktopConnectionState.Connected
            if (connected && !wasConnected) showConnectDialog = false
            wasConnected = connected
        }
        Dialog(onDismissRequest = { showConnectDialog = false }) {
            Surface(
                shape = RoundedCornerShape(RecorderRadii.xl),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(vertical = 24.dp)) {
                    RoomCodeInput(
                        connectionState = connectionState ?: DesktopConnectionState.Disconnected,
                        onConnect = onConnect,
                        onDisconnect = onDisconnect,
                    )
                    if (connectionState !is DesktopConnectionState.Connected) NoDesktopYetLink()
                }
            }
        }
    }
}

private const val CONNECTING_HINT_DELAY_MS = 5_000L
