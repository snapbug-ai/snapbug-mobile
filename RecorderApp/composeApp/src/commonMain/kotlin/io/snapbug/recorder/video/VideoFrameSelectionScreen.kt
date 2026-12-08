package io.snapbug.recorder.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.theme.RecorderColors
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.video_frames_cancel
import recorderapp.composeapp.generated.resources.video_frames_description_placeholder
import recorderapp.composeapp.generated.resources.video_frames_next
import recorderapp.composeapp.generated.resources.video_frames_title

/**
 * A single selectable video frame tile. [image] is optional — when null a navy
 * placeholder gradient is shown (frame extraction is platform-specific and may
 * not be available in [commonMain]). [durationLabel] is a pre-formatted chip
 * label (e.g. "0:08"); [selected] drives the green border + check overlay.
 */
data class FrameThumbnail(
    val id: Int,
    val image: ImageBitmap? = null,
    val durationLabel: String,
    val selected: Boolean = true,
)

private val SelectionGreen = RecorderColors.primaryContainer // 0xFF22C55E
private val JetBlack = Color(0xFF0D0D0D)
private val PlaceholderTop = Color(0xFF26304A)
private val PlaceholderBottom = Color(0xFF10203A)
private val UnselectedBorder = Color(0xFF2A3654)

/**
 * "Video · выбор кадров" — pick which recorded frames to attach to the bug
 * report and add a short description. Stateless with hoisted callbacks, matching
 * the recorder's other screens (RecordingScreen / ShareScreen / VideoReviewScreen).
 */
@Composable
fun VideoFrameSelectionScreen(
    frames: List<FrameThumbnail>,
    onCancel: () -> Unit,
    onNext: (description: String, selected: List<FrameThumbnail>) -> Unit,
) {
    val frameStates = remember(frames) { mutableStateListOf(*frames.toTypedArray()) }
    var description by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JetBlack)
            .systemBarsPadding(),
    ) {
        // Top bar: Отмена / Кадры (centered)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Text(stringResource(Res.string.video_frames_cancel), color = Color.White)
            }
            Text(
                text = stringResource(Res.string.video_frames_title),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
            )
        }

        // Frames grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(frameStates) { index, frame ->
                FrameTile(
                    frame = frame,
                    onToggle = {
                        frameStates[index] = frame.copy(selected = !frame.selected)
                    },
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Description
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(88.dp),
            placeholder = {
                Text(
                    stringResource(Res.string.video_frames_description_placeholder),
                    color = Color.White.copy(alpha = 0.5f),
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = SelectionGreen,
                focusedBorderColor = SelectionGreen,
                unfocusedBorderColor = UnselectedBorder,
            ),
            maxLines = 3,
        )

        Spacer(Modifier.height(12.dp))

        // Primary CTA
        Button(
            onClick = {
                onNext(description, frameStates.filter { it.selected })
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(48.dp),
            enabled = frameStates.any { it.selected },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = SelectionGreen,
                contentColor = Color.Black,
                disabledContainerColor = SelectionGreen.copy(alpha = 0.4f),
                disabledContentColor = Color.Black.copy(alpha = 0.6f),
            ),
        ) {
            Text(stringResource(Res.string.video_frames_next))
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun FrameTile(
    frame: FrameThumbnail,
    onToggle: () -> Unit,
) {
    val borderColor = if (frame.selected) SelectionGreen else UnselectedBorder
    Box(
        modifier = Modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(listOf(PlaceholderTop, PlaceholderBottom)),
            )
            .border(2.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle),
    ) {
        frame.image?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = if (frame.selected) 1f else 0.4f,
            )
        }

        // Selection check badge (top-end)
        if (frame.selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(SelectionGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        // Duration chip (bottom-start)
        Text(
            text = frame.durationLabel,
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}
