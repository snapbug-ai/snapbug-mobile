package io.snapbug.sdk.debugfeedback.video

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugNeutralButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkMonoFamily
import io.snapbug.tokens.SnapbugColors
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File

// The SDK theme is now Snapbug graphite (dark) — this video canvas no longer needs
// locally-pinned colors, it reduces to the shared SnapbugColors tokens (one accent).
private val MutedText = SnapbugColors.textSecondary
private val BackgroundColor = SnapbugColors.surface

/**
 * Video preview screen shown after recording stops.
 * User watches the recorded video, marks key positions on the seekbar,
 * then taps "Prepare" to upload to Desktop for transcription + frame extraction.
 */
@Composable
internal fun VideoPreviewScreen(
    videoFile: File,
    markers: List<Long>,
    maxMarkers: Int,
    onAddMarker: (Long) -> Unit,
    onRemoveMarker: (Long) -> Unit,
    onPrepare: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val exoPlayer = remember(videoFile) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    var currentMs by remember { mutableLongStateOf(0L) }
    var totalMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(exoPlayer) {
        while (true) {
            currentMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            totalMs = exoPlayer.duration.takeIf { it > 0 } ?: totalMs
            isPlaying = exoPlayer.isPlaying
            delay(80)
        }
    }

    VideoPreviewContent(
        markers = markers,
        maxMarkers = maxMarkers,
        currentMs = currentMs,
        totalMs = totalMs,
        isPlaying = isPlaying,
        onSeek = { exoPlayer.seekTo(it) },
        onTogglePlay = { if (isPlaying) exoPlayer.pause() else exoPlayer.play() },
        onAddMarker = { onAddMarker(currentMs) },
        onRemoveMarker = onRemoveMarker,
        onPrepare = onPrepare,
        onCancel = onCancel,
        player = { modifier ->
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                modifier = modifier,
            )
        },
    )
}

/**
 * Stateless body of [VideoPreviewScreen]. Playback state comes in ([currentMs], [totalMs],
 * [isPlaying]); [player] is the video surface slot — ExoPlayer's `PlayerView` in the app, a still
 * frame in the screenshot tests. [onAddMarker] marks the current position.
 */
@Composable
internal fun VideoPreviewContent(
    markers: List<Long>,
    maxMarkers: Int,
    currentMs: Long,
    totalMs: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onAddMarker: () -> Unit,
    onRemoveMarker: (Long) -> Unit,
    onPrepare: () -> Unit,
    onCancel: () -> Unit,
    player: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundColor)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) {
                Text(Strings.cancel, color = MutedText)
            }
            Spacer(Modifier.weight(1f))
            Text(
                Strings.markMoments(markers.size, maxMarkers),
                color = SnapbugColors.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.height(8.dp))

        // Video player
        player(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .background(SnapbugColors.surfaceContainerLowest),
        )

        Spacer(Modifier.height(12.dp))

        // Seekbar with red dots at marker positions
        Box(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Slider(
                value = currentMs.toFloat(),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..(totalMs.toFloat().coerceAtLeast(1f)),
                modifier = Modifier.fillMaxWidth(),
            )
            if (totalMs > 0) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 8.dp),
                ) {
                    val dot = 10.dp
                    // Position each marker proportionally along the real track width
                    // (maxWidth), not an arbitrary 1000dp scale. Offset spans
                    // 0..(track - dot) so the dot stays within the seekbar bounds.
                    val span = maxWidth - dot
                    markers.forEach { marker ->
                        val fraction = (marker.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = span * fraction)
                                .size(dot)
                                .background(SnapbugColors.error, CircleShape),
                        )
                    }
                }
            }
        }

        // Playback controls + Mark button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onTogglePlay,
            ) {
                Text(if (isPlaying) Strings.pause else Strings.play)
            }
            Text(
                text = "${formatMs(currentMs)} / ${formatMs(totalMs)}",
                color = MutedText,
                fontFamily = SnapbugSdkMonoFamily,
            )
            Spacer(Modifier.weight(1f))
            SnapbugNeutralButton(
                onClick = onAddMarker,
                enabled = markers.size < maxMarkers,
            ) {
                Text(Strings.mark)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Markers list
        if (markers.isEmpty()) {
            Text(
                Strings.tapMarkHint,
                color = MutedText,
                fontSize = 12.sp,
            )
        } else {
            Column(modifier = Modifier.heightIn(max = 160.dp)) {
                markers.forEach { marker ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(SnapbugColors.error, CircleShape),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatMs(marker),
                            color = SnapbugColors.onSurface,
                            fontFamily = SnapbugSdkMonoFamily,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onRemoveMarker(marker) }) {
                            Text(Strings.remove, color = MutedText)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // Prepare — the single accent CTA on this screen (upload to Desktop for transcription).
        SnapbugPrimaryButton(
            onClick = onPrepare,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Strings.prepare)
        }

        Spacer(Modifier.height(16.dp))
    }
}

private fun formatMs(ms: Long): String {
    val total = ms.coerceAtLeast(0)
    val minutes = total / 60_000
    val seconds = (total % 60_000) / 1000
    val tenths = (total % 1000) / 100
    return "%02d:%02d.%d".format(minutes, seconds, tenths)
}
