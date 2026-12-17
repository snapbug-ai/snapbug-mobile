package io.snapbug.recorder.connection

import io.snapbug.recorder.platform.isDebugBuild
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderTextField
import io.snapbug.recorder.platform.rememberQrScanner
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.connection_error_friendly
import recorderapp.composeapp.generated.resources.room_code_connected_p2p
import recorderapp.composeapp.generated.resources.room_code_connected_relay
import recorderapp.composeapp.generated.resources.room_code_connecting
import recorderapp.composeapp.generated.resources.room_code_not_found
import recorderapp.composeapp.generated.resources.room_code_scan_qr
import recorderapp.composeapp.generated.resources.room_code_title

/**
 * Which Snapbug backend the app authenticates against (Supabase project for Google sign-in).
 * Pairing doesn't use it: the SDK matches a typed room code against the known relays itself.
 */
object RelayEnvironment {
    var current by mutableStateOf(PairingEnvironment.Prod)
}

@Composable
fun RoomCodeInput(
    connectionState: DesktopConnectionState,
    onConnect: (ConnectionInfo) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 32.dp,
) {
    var code by remember { mutableStateOf("") }
    val isConnecting = connectionState is DesktopConnectionState.Connecting
    val isConnected = connectionState is DesktopConnectionState.Connected
    val errorState = connectionState as? DesktopConnectionState.Error
    // Never echo the SDK's transport text; it is English and technical.
    val error = when {
        errorState == null -> null
        errorState.roomNotFound -> stringResource(Res.string.room_code_not_found)
        else -> stringResource(Res.string.connection_error_friendly)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(Res.string.room_code_title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RecorderTextField(
                value = code,
                onValueChange = { new ->
                    val digits = new.filter { it.isDigit() }.take(CODE_LENGTH)
                    code = digits
                    // The sixth digit completes the code; connecting on it saves a tap on a
                    // button that could not do anything else anyway.
                    if (digits.length == CODE_LENGTH && !isConnected) connect(digits, onConnect)
                },
                placeholder = "000000",
                mono = true,
                textStyle = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                letterSpacing = 2.sp,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                // Editable while Connecting too: a stuck attempt on the wrong env/code
                // must be fixable without disconnecting first. Locked only when Connected.
                enabled = !isConnected,
                modifier = Modifier.weight(1f),
            )

            if (isConnected) {
                ArrowCircleButton(
                    onClick = onDisconnect,
                    backgroundColor = MaterialTheme.colorScheme.error,
                )
            } else {
                // Show progress while Connecting, but keep the (re)connect button live so
                // the user can retarget env/code mid-attempt instead of being locked out.
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ArrowCircleButton(
                    onClick = { connect(code, onConnect) },
                    enabled = code.length == CODE_LENGTH,
                    backgroundColor = RecorderColors.accent,
                )
            }
        }

        if (!isConnected) {
            // The desktop shows a QR next to the code; scanning it also carries the relay host.
            val scanQr = rememberQrScanner(onScanned = onConnect)
            Spacer(modifier = Modifier.height(8.dp))
            RecorderButton(
                text = stringResource(Res.string.room_code_scan_qr),
                onClick = scanQr,
                style = RecorderButtonStyle.Text,
                icon = Icons.Default.QrCodeScanner,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isConnected) {
            val connectedState = connectionState as? DesktopConnectionState.Connected
            val isP2p = connectedState?.viaWebRtc == true
            // Shared "connected" status color from design-tokens; p2p vs relay is shown as text.
            val statusColor by animateColorAsState(RecorderColors.statusConnected)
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
                    text = if (isP2p) {
                        stringResource(Res.string.room_code_connected_p2p)
                    } else {
                        stringResource(Res.string.room_code_connected_relay)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                )
            }
        }

        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Release builds pin a typed code to production, so users never wait on the dev relay.
 * Debug builds hand the code over without a host and the SDK tries every known relay.
 * A QR or link that names its relay (including dev) is not affected.
 */
private fun connect(code: String, onConnect: (ConnectionInfo) -> Unit) {
    if (code.length != CODE_LENGTH) return
    val relayHost = if (isDebugBuild) null else PairingEnvironment.Prod.relayHost
    onConnect(ConnectionInfo(relayHost = relayHost, roomCode = code))
}

private const val CODE_LENGTH = 6

@Composable
private fun ArrowCircleButton(
    onClick: () -> Unit,
    backgroundColor: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (enabled) backgroundColor
                  else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val arrowColor = if (enabled) RecorderColors.surface
                     else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bgColor)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val strokeWidth = 2.5.dp.toPx()
            val midY = size.height / 2
            val left = size.width * 0.15f
            val right = size.width * 0.85f
            val headSize = size.width * 0.3f

            drawLine(
                color = arrowColor,
                start = Offset(left, midY),
                end = Offset(right, midY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            val path = Path().apply {
                moveTo(right - headSize, midY - headSize)
                lineTo(right, midY)
                lineTo(right - headSize, midY + headSize)
            }
            drawPath(
                path = path,
                color = arrowColor,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}
