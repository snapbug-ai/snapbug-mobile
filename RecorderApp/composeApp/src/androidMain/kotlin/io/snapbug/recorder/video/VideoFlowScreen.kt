package io.snapbug.recorder.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.snapbug.sdk.debugfeedback.video.FrameExtractor
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.video_extracting_frames

sealed interface VideoFlowState {
    data object Preview : VideoFlowState
    data class Extracting(val markers: List<Long>) : VideoFlowState
    data class Review(val frames: List<ReviewFrame>) : VideoFlowState
}

/**
 * Full video flow: Preview -> Extract frames -> Review -> Done
 */
@Composable
fun VideoFlowScreen(
    videoPath: String,
    onDone: (videoPath: String, description: String, annotatedFrames: List<ByteArray>) -> Unit,
    onDismiss: () -> Unit,
) {
    var state by remember { mutableStateOf<VideoFlowState>(VideoFlowState.Preview) }

    when (val current = state) {
        is VideoFlowState.Preview -> {
            VideoPreviewScreen(
                videoPath = videoPath,
                onPrepare = { markers ->
                    state = VideoFlowState.Extracting(markers)
                },
                onDismiss = onDismiss,
            )
        }

        is VideoFlowState.Extracting -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .systemBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF22C55E))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(Res.string.video_extracting_frames), color = Color.White)
                }
            }

            LaunchedEffect(current.markers) {
                val extractedFrames = withContext(Dispatchers.IO) {
                    FrameExtractor.extractFrames(videoPath, current.markers)
                }
                val reviewFrames = extractedFrames.mapIndexed { index, frame ->
                    ReviewFrame(
                        index = index,
                        timestampMs = frame.timestampMs,
                        originalBytes = frame.jpegBytes,
                    )
                }
                state = VideoFlowState.Review(reviewFrames)
            }
        }

        is VideoFlowState.Review -> {
            VideoReviewScreen(
                frames = current.frames,
                onNext = { description, selectedFrames ->
                    val frameBytes = selectedFrames.map { it.annotatedBytes ?: it.originalBytes }
                    onDone(videoPath, description, frameBytes)
                },
                onDismiss = onDismiss,
            )
        }
    }
}
