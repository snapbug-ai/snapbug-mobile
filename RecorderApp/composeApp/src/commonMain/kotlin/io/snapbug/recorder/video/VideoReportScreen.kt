package io.snapbug.recorder.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderButtonStyle
import io.snapbug.recorder.designsystem.RecorderRadii
import io.snapbug.recorder.report.ProjectSelector
import io.snapbug.recorder.report.ReportTypeSelector
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.video_report_cancel
import recorderapp.composeapp.generated.resources.video_report_description_placeholder
import recorderapp.composeapp.generated.resources.video_report_send
import recorderapp.composeapp.generated.resources.video_report_title
import recorderapp.composeapp.generated.resources.video_share

/**
 * The recorded video as one report: the player, Bug/Idea, a description, Send. The whole video
 * goes out; the desktop cuts it into frames by the voice track, the same path as the SDK sheet.
 */
@Composable
fun VideoReportScreen(
    videoPath: String,
    projects: List<ProjectRef>,
    onSend: (description: String) -> Unit,
    onShare: (videoPath: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val player = rememberVideoPlayerState(videoPath)
    var description by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RecorderButton(
                text = stringResource(Res.string.video_report_cancel),
                onClick = onDismiss,
                style = RecorderButtonStyle.Text,
            )
            Text(
                text = stringResource(Res.string.video_report_title),
                color = RecorderColors.onSurface,
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.size(48.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(RecorderRadii.sm)),
            contentAlignment = Alignment.Center,
        ) {
            VideoSurface(state = player, modifier = Modifier.fillMaxSize())
            // Transparent overlay owns the tap: native video views do not reliably pass touches to Compose.
            Box(Modifier.fillMaxSize().clickable { player.togglePlay() })
            if (!player.isPlaying) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ReportTypeSelector(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        )

        ProjectSelector(
            projects = projects,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp),
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            placeholder = {
                Text(stringResource(Res.string.video_report_description_placeholder), color = RecorderColors.textTertiary)
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = RecorderColors.onSurface,
                unfocusedTextColor = RecorderColors.onSurface,
                cursorColor = RecorderColors.accent,
                focusedBorderColor = RecorderColors.accent,
                unfocusedBorderColor = RecorderColors.outlineVariant,
            ),
            minLines = 2,
            maxLines = 4,
        )

        Spacer(Modifier.height(8.dp))

        RecorderButton(
            text = stringResource(Res.string.video_report_send),
            onClick = { onSend(description) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        )
        RecorderButton(
            text = stringResource(Res.string.video_share),
            onClick = { onShare(videoPath) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            style = RecorderButtonStyle.Secondary,
        )
        Spacer(Modifier.height(4.dp))
    }
}
