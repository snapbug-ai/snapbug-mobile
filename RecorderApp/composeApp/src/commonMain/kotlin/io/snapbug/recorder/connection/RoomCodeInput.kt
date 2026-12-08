package io.snapbug.recorder.connection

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.room_code_connected
import recorderapp.composeapp.generated.resources.room_code_connected_p2p
import recorderapp.composeapp.generated.resources.room_code_connected_relay
import recorderapp.composeapp.generated.resources.room_code_connecting
import recorderapp.composeapp.generated.resources.room_code_disconnect
import recorderapp.composeapp.generated.resources.room_code_not_found
import recorderapp.composeapp.generated.resources.room_code_title

/**
 * Which Snapbug backend the app authenticates against (Supabase project for Google sign-in).
 * Pairing no longer reads it — a typed room code is matched against the known relays by
 * the SDK itself — so this only follows the login screen's environment picker.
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
) {
    var code by remember { mutableStateOf("") }
    val isConnecting = connectionState is DesktopConnectionState.Connecting
    val isConnected = connectionState is DesktopConnectionState.Connected
    val errorState = connectionState as? DesktopConnectionState.Error
    // Only the rejected-code case has a phrasing of our own; the rest is the SDK's text.
    val error = when {
        errorState == null -> null
        errorState.roomNotFound -> stringResource(Res.string.room_code_not_found)
        else -> errorState.message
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
                .padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = code,
                onValueChange = { new ->
                    val digits = new.filter { it.isDigit() }.take(CODE_LENGTH)
                    code = digits
                    // The sixth digit completes the code; connecting on it saves a tap on a
                    // button that could not do anything else anyway.
                    if (digits.length == CODE_LENGTH && !isConnected) connect(digits, onConnect)
                },
                placeholder = {
                    Text(
                        text = "000000",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            textAlign = TextAlign.Center,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 4.sp,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                // Editable while Connecting too: a stuck attempt on the wrong env/code
                // must be fixable without disconnecting first. Locked only when Connected.
                enabled = !isConnected,
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.headlineMedium.copy(
                    textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 4.sp,
                ),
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
                    backgroundColor = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isConnected) {
            val connectedState = connectionState as? DesktopConnectionState.Connected
            val isP2p = connectedState?.viaWebRtc == true
            // Единый статус-цвет "connected" из design-tokens; p2p/relay различаем текстом.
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
 * Hands the code to the SDK without a relay host: six digits say nothing about which relay
 * minted them, so the SDK tries the known ones instead of making the user pick an
 * environment it can work out itself.
 */
private fun connect(code: String, onConnect: (ConnectionInfo) -> Unit) {
    if (code.length != CODE_LENGTH) return
    onConnect(ConnectionInfo(relayHost = null, roomCode = code))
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
    val arrowColor = if (enabled) Color.White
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

            // Arrow line
            drawLine(
                color = arrowColor,
                start = Offset(left, midY),
                end = Offset(right, midY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            // Arrow head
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
