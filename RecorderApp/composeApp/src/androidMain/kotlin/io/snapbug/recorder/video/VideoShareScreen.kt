package io.snapbug.recorder.video

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.share.SendToDesktopState
import io.snapbug.recorder.theme.snapbugGradientBackground
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.share_screen_back
import recorderapp.composeapp.generated.resources.share_screen_not_connected
import recorderapp.composeapp.generated.resources.share_screen_send_error
import recorderapp.composeapp.generated.resources.share_screen_send_to_desktop
import recorderapp.composeapp.generated.resources.share_screen_sending
import recorderapp.composeapp.generated.resources.share_screen_sent
import recorderapp.composeapp.generated.resources.share_screen_share
import recorderapp.composeapp.generated.resources.video_share_frames_badge
import recorderapp.composeapp.generated.resources.video_share_title

@Composable
fun VideoShareScreen(
    selectedFrames: List<ReviewFrame>,
    connectionState: DesktopConnectionState,
    sendState: SendToDesktopState,
    onShare: () -> Unit,
    onSendToDesktop: () -> Unit,
    onBack: () -> Unit,
) {
    val previewBitmap = remember(selectedFrames) {
        val bytes = selectedFrames.first().let { it.annotatedBytes ?: it.originalBytes }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }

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
            text = stringResource(Res.string.video_share_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Frames badge
        Text(
            text = stringResource(Res.string.video_share_frames_badge, selectedFrames.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Preview (first selected frame)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        val isConnected = connectionState is DesktopConnectionState.Connected

        if (isConnected) {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VideoSendToDesktopButton(
                    sendState = sendState,
                    onSendToDesktop = onSendToDesktop,
                    modifier = Modifier.weight(1f).height(56.dp),
                )
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.height(56.dp),
                ) {
                    Text(stringResource(Res.string.share_screen_share))
                }
            }
        } else {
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
private fun VideoSendToDesktopButton(
    sendState: SendToDesktopState,
    onSendToDesktop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSending = sendState == SendToDesktopState.SENDING

    Button(
        onClick = onSendToDesktop,
        modifier = modifier,
        enabled = sendState != SendToDesktopState.SENDING && sendState != SendToDesktopState.SENT,
        colors = ButtonDefaults.buttonColors(
            containerColor = when (sendState) {
                SendToDesktopState.SENT -> MaterialTheme.colorScheme.tertiary
                SendToDesktopState.ERROR -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.secondary
            },
        ),
    ) {
        when {
            isSending -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondary,
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.share_screen_sending))
            }
            sendState == SendToDesktopState.SENT -> {
                Text(stringResource(Res.string.share_screen_sent))
            }
            sendState == SendToDesktopState.ERROR -> {
                Text(stringResource(Res.string.share_screen_send_error))
            }
            else -> {
                Text(stringResource(Res.string.share_screen_send_to_desktop))
            }
        }
    }
}
