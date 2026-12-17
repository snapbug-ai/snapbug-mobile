package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.tokens.SnapbugColors
import io.snapbug.sdk.debugfeedback.sheet.lobbyStatusText
import io.snapbug.sdk.pairing.LobbyPresence
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import io.snapbug.sdk.R
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.startSdkScreen
import io.snapbug.sdk.debugfeedback.theme.SnapbugGhostButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import io.snapbug.sdk.debugfeedback.qr.QrScannerActivity

class RoomCodeActivity : ComponentActivity(), SnapbugOwnUi {

    private var codeState = mutableStateOf("")

    /**
     * Kicks off the connection and closes the dialog at once: the relay handshake can take
     * seconds and the bubble's connection dot already reports progress, so nobody is held
     * on this screen. `relayHost = null` lets the SDK walk the known relays for the code —
     * a hand-typed code says nothing about the environment it came from.
     */
    private fun connect(code: String) {
        if (code.length != CODE_LENGTH) return
        Snapbug.instance?.updateRelay(relayHost = null, roomCode = code)
        finish()
    }

    /** Drops the QR/typed-code pairing: the lobby's current assignment takes over at once. */
    private fun forgetManualPairing() {
        Snapbug.instance?.updateRelay(relayHost = null, roomCode = null)
        finish()
    }

    private fun launchQrScanner() {
        // QrScannerActivity handles connection itself, then finishes
        QrScannerActivity.launch(this)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SnapbugSdkTheme {
            var code by codeState
            val focusRequester = remember { FocusRequester() }
            val keyboardController = LocalSoftwareKeyboardController.current
            val sdk = remember { runCatching { Snapbug.instance }.getOrNull() }
            // With a project key the phone pairs itself through the team lobby: the screen
            // shows where that stands, the code below is only a fallback.
            val lobby by remember { sdk?.lobbyPresence ?: MutableStateFlow(null) }.collectAsState()
            val connection by remember { sdk?.connectionState ?: MutableStateFlow(null) }.collectAsState()
            val manualPairing = sdk?.hasManualPairing == true

            LaunchedEffect(Unit) {
                // Not over the lobby status: the keyboard would hide it, and typing is the fallback.
                if (sdk?.lobbyPresence?.value != null) return@LaunchedEffect
                focusRequester.requestFocus()
                keyboardController?.show()
            }

            AlertDialog(
                onDismissRequest = { finish() },
                title = { Text(Strings.roomCodeTitle) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // Setup instructions: make it clear the inspector runs on the
                        // desktop and the code comes from there.
                        val uriHandler = LocalUriHandler.current
                        val teamLobby = lobby
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (teamLobby != null) {
                                Text(
                                    text = Strings.lobbyIntro,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                LobbyStatusLine(
                                    text = lobbyStatusText(
                                        teamLobby,
                                        connected = connection is SnapbugConnectionState.Connected,
                                        manualPairing = manualPairing,
                                    ),
                                    tone = when {
                                        manualPairing -> MaterialTheme.colorScheme.outline
                                        connection is SnapbugConnectionState.Connected -> SnapbugColors.statusSent
                                        teamLobby == LobbyPresence.OFFLINE -> SnapbugColors.error
                                        else -> SnapbugColors.statusLocal
                                    },
                                )
                                if (manualPairing) {
                                    SnapbugGhostButton(onClick = { forgetManualPairing() }) {
                                        Text(Strings.lobbyForgetManual)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = Strings.lobbyManualHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = Strings.connectSetupIntro,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SetupStep("1", Strings.connectSetupStep1) {
                                    uriHandler.openUri(Strings.connectGetUrl)
                                }
                                SetupStep("2", Strings.connectSetupStep2)
                                SetupStep("3", Strings.connectSetupStep3)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Hidden text field that captures input
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    focusRequester.requestFocus()
                                    keyboardController?.show()
                                },
                        ) {
                            BasicTextField(
                                value = code,
                                onValueChange = { new ->
                                    val digits = new.filter { it.isDigit() }.take(CODE_LENGTH)
                                    code = digits
                                    // The sixth digit is the whole code: waiting for a separate
                                    // Connect tap adds nothing but a step.
                                    if (digits.length == CODE_LENGTH) connect(digits)
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                textStyle = TextStyle(color = Color.Transparent, fontSize = 16.sp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .focusRequester(focusRequester)
                                    .alpha(0.01f),
                            )
                            // Visual cells
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (i in 0 until CODE_LENGTH) {
                                    DigitCell(
                                        digit = code.getOrNull(i),
                                        isFocused = code.length == i,
                                        onClick = {
                                            focusRequester.requestFocus()
                                            keyboardController?.show()
                                        },
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        SnapbugGhostButton(onClick = { launchQrScanner() }) {
                            Icon(
                                painter = painterResource(R.drawable.snapbug_ic_camera),
                                contentDescription = null, // the label says it
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(Strings.menuScanQr)
                        }

                    }
                },
                confirmButton = {
                    SnapbugGhostButton(
                        onClick = { connect(code) },
                        enabled = code.length == CODE_LENGTH,
                    ) { Text(Strings.roomCodeConnect) }
                },
                dismissButton = {
                    SnapbugGhostButton(onClick = { finish() }) { Text(Strings.cancel) }
                },
            )
            }
        }
    }

    companion object {
        private const val CODE_LENGTH = 6

        fun launch(context: Context) {
            // From the report sheet — on top of it, Back returns to it (see startSdkScreen).
            context.startSdkScreen(Intent(context, RoomCodeActivity::class.java))
        }
    }
}

/** The lobby status: a colored dot and one line, like the inspector's status pills. */
@Composable
private fun LobbyStatusLine(text: String, tone: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(tone, CircleShape))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SetupStep(number: String, text: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 11.sp,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DigitCell(digit: Char?, isFocused: Boolean, onClick: () -> Unit) {
    val borderColor = when {
        isFocused -> MaterialTheme.colorScheme.primary
        digit != null -> MaterialTheme.colorScheme.outline
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(onClick = onClick)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(SnapbugSdkRadii.small),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = digit?.toString() ?: "",
            style = TextStyle(
                fontSize = 22.sp,
                textAlign = TextAlign.Center,
            ),
        )
    }
}
