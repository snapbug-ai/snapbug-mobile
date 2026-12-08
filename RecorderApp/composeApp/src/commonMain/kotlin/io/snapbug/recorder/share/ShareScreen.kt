package io.snapbug.recorder.share

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import io.snapbug.recorder.theme.snapbugGradientBackground
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily

import androidx.compose.ui.unit.dp
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.designsystem.MeshButtonState
import io.snapbug.recorder.designsystem.MeshGradientButton
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.share_conn_type_p2p
import recorderapp.composeapp.generated.resources.share_conn_type_relay
import recorderapp.composeapp.generated.resources.share_connected_to_inspector
import recorderapp.composeapp.generated.resources.share_saved_on_device
import recorderapp.composeapp.generated.resources.share_screen_back
import recorderapp.composeapp.generated.resources.share_screen_send_to_desktop
import recorderapp.composeapp.generated.resources.share_screen_share

import recorderapp.composeapp.generated.resources.share_screen_title

@Composable
fun ShareScreen(
    imageBitmap: ImageBitmap,
    freeStrRemaining: Int,
    connectionState: DesktopConnectionState,
    sendState: SendToDesktopState,
    onShare: () -> Unit,
    onSendToDesktop: () -> Unit,
    onGenerateStr: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .snapbugGradientBackground()
            .systemBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text(stringResource(Res.string.share_screen_back))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(Res.string.share_screen_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(Res.string.share_saved_on_device),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )

        val connected = connectionState as? DesktopConnectionState.Connected
        if (connected != null) {
            Spacer(modifier = Modifier.height(8.dp))
            ConnectionStatusRow(isP2p = connected.viaWebRtc)
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Screenshot preview
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        val isConnected = connected != null

        if (isConnected) {
            // Connected: primary Send to Inspector (mesh) + secondary Share
            SendToDesktopButton(
                connectionState = connectionState,
                sendState = sendState,
                onSendToDesktop = onSendToDesktop,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(stringResource(Res.string.share_screen_share))
            }
        } else {
            // Not connected: only Share
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(stringResource(Res.string.share_screen_share))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ConnectionStatusRow(isP2p: Boolean) {
    // Единый статус-цвет "connected" из design-tokens; тип p2p/relay различаем моно-текстом.
    val statusColor = RecorderColors.statusConnected
    val dimColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(statusColor)
        )
        Text(
            text = stringResource(Res.string.share_connected_to_inspector),
            style = MaterialTheme.typography.bodyMedium,
            color = dimColor,
        )
        Text(
            text = if (isP2p) {
                stringResource(Res.string.share_conn_type_p2p)
            } else {
                stringResource(Res.string.share_conn_type_relay)
            },
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = dimColor,
        )
    }
}

enum class SendToDesktopState {
    IDLE,
    SENDING,
    SENT,
    ERROR,
}

@Composable
private fun SendToDesktopButton(
    connectionState: DesktopConnectionState,
    sendState: SendToDesktopState,
    onSendToDesktop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConnected = connectionState is DesktopConnectionState.Connected
    val meshState = when (sendState) {
        SendToDesktopState.IDLE -> MeshButtonState.IDLE
        SendToDesktopState.SENDING -> MeshButtonState.LOADING
        SendToDesktopState.SENT -> MeshButtonState.SUCCESS
        SendToDesktopState.ERROR -> MeshButtonState.ERROR
    }
    MeshGradientButton(
        text = stringResource(Res.string.share_screen_send_to_desktop),
        onClick = onSendToDesktop,
        modifier = modifier,
        state = meshState,
        enabled = isConnected &&
            sendState != SendToDesktopState.SENDING &&
            sendState != SendToDesktopState.SENT,
    )
}
