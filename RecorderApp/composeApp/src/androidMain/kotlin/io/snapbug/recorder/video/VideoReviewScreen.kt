package io.snapbug.recorder.video

import android.graphics.BitmapFactory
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.AnnotationScreen
import io.snapbug.annotation.ToolChip
import io.snapbug.annotation.renderAnnotations
import io.snapbug.recorder.annotation.rememberRecorderAnnotationStrings
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.annotation_share
import recorderapp.composeapp.generated.resources.video_review_cancel
import recorderapp.composeapp.generated.resources.video_review_description_placeholder
import recorderapp.composeapp.generated.resources.video_review_frame_at
import recorderapp.composeapp.generated.resources.video_review_next
import recorderapp.composeapp.generated.resources.video_review_title

data class ReviewFrame(
    val index: Int,
    val timestampMs: Long,
    val originalBytes: ByteArray,
    var annotatedBytes: ByteArray? = null,
    var selected: Boolean = true,
)

@Composable
fun VideoReviewScreen(
    frames: List<ReviewFrame>,
    onNext: (description: String, selectedFrames: List<ReviewFrame>) -> Unit,
    onDismiss: () -> Unit,
) {
    val frameStates = remember { mutableStateListOf(*frames.toTypedArray()) }
    var description by remember { mutableStateOf("") }
    var annotatingFrameIndex by remember { mutableStateOf<Int?>(null) }

    val annotatingIdx = annotatingFrameIndex
    if (annotatingIdx != null) {
        val frame = frameStates[annotatingIdx]
        val bytes = frame.annotatedBytes ?: frame.originalBytes
        val bitmap = remember(bytes) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
        }
        AnnotationScreen(
            imageBitmap = bitmap,
            strings = rememberRecorderAnnotationStrings(),
            showArrowLabelDialog = true,
            colors = AnnotationColorScheme.light(),
            bottomBar = { annotations ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Spacer(Modifier.weight(1f))
                    ToolChip(
                        text = stringResource(Res.string.annotation_share),
                        isActive = true,
                    ) {
                        if (annotations.isNotEmpty()) {
                            val source = frame.annotatedBytes ?: frame.originalBytes
                            val rendered = renderAnnotations(source, annotations.toList())
                            if (rendered != null) {
                                frameStates[annotatingIdx] = frame.copy(
                                    annotatedBytes = rendered,
                                    selected = true,
                                )
                            }
                        }
                        annotatingFrameIndex = null
                    }
                }
            },
            onDismiss = { annotatingFrameIndex = null },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding(),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.video_review_cancel), color = Color.White)
            }
            Text(
                text = stringResource(Res.string.video_review_title),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.size(48.dp))
        }

        // Frames grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (frameStates.size <= 4) 2 else 3),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(frameStates) { index, frame ->
                FrameThumbnail(
                    frame = frame,
                    onClick = { annotatingFrameIndex = index },
                    onToggleSelect = {
                        frameStates[index] = frame.copy(selected = !frame.selected)
                    },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Description
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(80.dp),
            placeholder = {
                Text(stringResource(Res.string.video_review_description_placeholder), color = Color.Gray)
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Color.White,
                focusedBorderColor = Color(0xFF22C55E),
                unfocusedBorderColor = Color.Gray,
            ),
            maxLines = 3,
        )

        Spacer(Modifier.height(8.dp))

        // Next button
        Button(
            onClick = {
                val selected = frameStates.filter { it.selected }
                onNext(description, selected)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(48.dp),
            enabled = frameStates.any { it.selected },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
        ) {
            Text(stringResource(Res.string.video_review_next), color = Color.Black)
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun FrameThumbnail(
    frame: ReviewFrame,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val bytes = frame.annotatedBytes ?: frame.originalBytes
    val bitmap = remember(bytes) {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
    val borderColor = if (frame.selected) Color(0xFF22C55E) else Color(0xFF444444)

    Box(
        modifier = Modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(8.dp))
            .border(2.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .then(if (!frame.selected) Modifier.background(Color.Black.copy(alpha = 0.5f)) else Modifier),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = stringResource(Res.string.video_review_frame_at, frame.timestampMs),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = if (frame.selected) 1f else 0.4f,
            )
        }

        // Timestamp
        Text(
            text = formatTimeShort(frame.timestampMs),
            color = Color.White,
            fontSize = 10.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )

        // Annotated indicator
        if (frame.annotatedBytes != null) {
            Text(
                text = "\u270F\uFE0F",
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp),
            )
        }

        // Select toggle
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (frame.selected) Color(0xFF22C55E) else Color(0xFF666666))
                .clickable(onClick = onToggleSelect),
            contentAlignment = Alignment.Center,
        ) {
            if (frame.selected) {
                Text("\u2713", color = Color.Black, fontSize = 14.sp)
            }
        }
    }
}

private fun formatTimeShort(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
