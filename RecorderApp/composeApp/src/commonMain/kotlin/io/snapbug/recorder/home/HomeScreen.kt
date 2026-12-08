package io.snapbug.recorder.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import io.snapbug.recorder.connection.ConnectionIndicator
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.connection.RoomCodeInput
import io.snapbug.recorder.connection.toConnectionIndicator
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import io.snapbug.recorder.cta.CtaBanner
import io.snapbug.recorder.designsystem.MeshGradientButton
import io.snapbug.recorder.platform.rememberImagePicker
import io.snapbug.recorder.platform.rememberOverlayLauncher
import io.snapbug.recorder.splash.SnapbugLogo
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.home_hint_gallery
import recorderapp.composeapp.generated.resources.home_hint_overlay_permission
import recorderapp.composeapp.generated.resources.home_hint_overlay_ready
import recorderapp.composeapp.generated.resources.home_sign_in
import recorderapp.composeapp.generated.resources.home_start
import recorderapp.composeapp.generated.resources.home_subtitle
import recorderapp.composeapp.generated.resources.connection_error
import recorderapp.composeapp.generated.resources.connection_offline
import recorderapp.composeapp.generated.resources.login_sign_out
import recorderapp.composeapp.generated.resources.login_signed_in_as
import recorderapp.composeapp.generated.resources.room_code_connected_p2p
import recorderapp.composeapp.generated.resources.room_code_connected_relay
import recorderapp.composeapp.generated.resources.room_code_connecting

@Composable
fun HomeScreen(
    onImagePicked: (ImageBitmap, ByteArray) -> Unit,
    onOpenIssues: () -> Unit = {},
    showCtaBanner: Boolean = false,
    connectionState: DesktopConnectionState? = null,
    onConnect: (ConnectionInfo) -> Unit = {},
    onDisconnect: () -> Unit = {},
    signedInLabel: String? = null,
    onSignOut: () -> Unit = {},
    onSignIn: (() -> Unit)? = null,
) {
    val launchPicker = rememberImagePicker(onImagePicked)
    val overlayLauncher = rememberOverlayLauncher()
    var showConnectDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        SnapbugLogo()

        Spacer(modifier = Modifier.height(8.dp))

        val indicator = connectionState.toConnectionIndicator()
        // Единые статус-цвета из design-tokens (connected/disconnected/reconnecting),
        // синхронизированы с расширением и инспектором.
        val badgeColor = when (indicator) {
            ConnectionIndicator.CONNECTED_P2P -> RecorderColors.statusConnected
            ConnectionIndicator.CONNECTED_RELAY -> RecorderColors.statusConnected
            ConnectionIndicator.CONNECTING -> RecorderColors.statusReconnecting
            ConnectionIndicator.OFFLINE -> RecorderColors.statusDisconnected
            ConnectionIndicator.ERROR -> RecorderColors.statusDisconnected
        }
        val badgeLabel = when (indicator) {
            ConnectionIndicator.CONNECTED_P2P -> stringResource(Res.string.room_code_connected_p2p)
            ConnectionIndicator.CONNECTED_RELAY -> stringResource(Res.string.room_code_connected_relay)
            ConnectionIndicator.CONNECTING -> stringResource(Res.string.room_code_connecting)
            ConnectionIndicator.OFFLINE -> stringResource(Res.string.connection_offline)
            ConnectionIndicator.ERROR -> stringResource(Res.string.connection_error)
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(badgeColor.copy(alpha = 0.15f))
                .clickable { showConnectDialog = true }
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(badgeColor, CircleShape),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = badgeColor,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (signedInLabel != null) {
            Text(
                text = stringResource(Res.string.login_signed_in_as, signedInLabel),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onSignOut) {
                Text(stringResource(Res.string.login_sign_out))
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else if (onSignIn != null) {
            // Sign-in is optional (Google only) — never a wall.
            TextButton(onClick = onSignIn) {
                Text(stringResource(Res.string.home_sign_in))
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        Text(
            text = stringResource(Res.string.home_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(48.dp))

        MeshGradientButton(
            text = stringResource(Res.string.home_start),
            onClick = {
                if (overlayLauncher.isAvailable) {
                    overlayLauncher.launch()
                } else {
                    launchPicker()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = when {
                overlayLauncher.isAvailable && overlayLauncher.hasPermission ->
                    stringResource(Res.string.home_hint_overlay_ready)
                overlayLauncher.isAvailable ->
                    stringResource(Res.string.home_hint_overlay_permission)
                else ->
                    stringResource(Res.string.home_hint_gallery)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth(),
        )

        // Уже подключён к десктопу — звать туда незачем: отчёты и так уходят в Snapbug.
        if (showCtaBanner && connectionState !is DesktopConnectionState.Connected) {
            Spacer(modifier = Modifier.height(48.dp))
            CtaBanner()
        }
    }

    if (showConnectDialog) {
        // Auto-dismiss once the pairing actually lands so the user isn't left
        // staring at the form after a successful connect.
        LaunchedEffect(connectionState) {
            if (connectionState is DesktopConnectionState.Connected) {
                showConnectDialog = false
            }
        }
        Dialog(onDismissRequest = { showConnectDialog = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                RoomCodeInput(
                    connectionState = connectionState ?: DesktopConnectionState.Disconnected,
                    onConnect = onConnect,
                    onDisconnect = onDisconnect,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}
