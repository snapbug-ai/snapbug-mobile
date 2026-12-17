package io.snapbug.recorder.desktop

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderRadii
import io.snapbug.recorder.platform.rememberShareText
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.cta_desktop_link
import recorderapp.composeapp.generated.resources.desktop_setup_close
import recorderapp.composeapp.generated.resources.desktop_setup_copied
import recorderapp.composeapp.generated.resources.desktop_setup_copy
import recorderapp.composeapp.generated.resources.desktop_setup_no_desktop
import recorderapp.composeapp.generated.resources.desktop_setup_send
import recorderapp.composeapp.generated.resources.desktop_setup_share_text
import recorderapp.composeapp.generated.resources.desktop_setup_step1
import recorderapp.composeapp.generated.resources.desktop_setup_step2
import recorderapp.composeapp.generated.resources.desktop_setup_step3
import recorderapp.composeapp.generated.resources.desktop_setup_title

/**
 * How to get Snapbug onto a computer. The desktop app is installed on the computer, not
 * the phone, so the main action sends the download link there instead of opening it here.
 */
@Composable
fun DesktopSetupDialog(onDismiss: () -> Unit) {
    val link = stringResource(Res.string.cta_desktop_link)
    val url = "https://$link"
    val shareText = stringResource(Res.string.desktop_setup_share_text, url)
    val share = rememberShareText()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(RecorderRadii.xl),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(Res.string.desktop_setup_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Step(1, stringResource(Res.string.desktop_setup_step1, link))
                Step(2, stringResource(Res.string.desktop_setup_step2))
                Step(3, stringResource(Res.string.desktop_setup_step3))
                Spacer(Modifier.height(4.dp))
                RecorderButton(
                    text = stringResource(Res.string.desktop_setup_send),
                    onClick = { share(shareText) },
                    icon = Icons.Outlined.Send,
                    modifier = Modifier.fillMaxWidth(),
                )
                RecorderButton(
                    text = stringResource(if (copied) Res.string.desktop_setup_copied else Res.string.desktop_setup_copy),
                    onClick = {
                        clipboard.setText(AnnotatedString(url))
                        copied = true
                    },
                    style = RecorderButtonStyle.Secondary,
                    icon = Icons.Outlined.ContentCopy,
                    modifier = Modifier.fillMaxWidth(),
                )
                RecorderButton(
                    text = stringResource(Res.string.desktop_setup_close),
                    onClick = onDismiss,
                    style = RecorderButtonStyle.Text,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Text link that opens [DesktopSetupDialog]; sits under the room-code input. */
@Composable
fun NoDesktopYetLink(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    RecorderButton(
        text = stringResource(Res.string.desktop_setup_no_desktop),
        onClick = { open = true },
        style = RecorderButtonStyle.Text,
        modifier = modifier.fillMaxWidth(),
    )
    if (open) DesktopSetupDialog(onDismiss = { open = false })
}

@Composable
private fun Step(number: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(RecorderColors.accent.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = RecorderColors.accent,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
