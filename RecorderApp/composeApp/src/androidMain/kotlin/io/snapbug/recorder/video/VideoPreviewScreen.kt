package io.snapbug.recorder.video

import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.video_preview_cancel
import recorderapp.composeapp.generated.resources.video_preview_mark_count
import recorderapp.composeapp.generated.resources.video_preview_prepare
import recorderapp.composeapp.generated.resources.video_preview_title

private const val MAX_MARKERS = 8
private const val DEDUP_THRESHOLD_MS = 250L

@Composable
fun VideoPreviewScreen(
    videoPath: String,
    onPrepare: (markers: List<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val markers = remember { mutableStateListOf<Long>() }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var isPlaying by remember { mutableStateOf(true) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse("file://$videoPath")))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(1)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Update position periodically
    LaunchedEffect(isPlaying) {
        while (true) {
            currentPositionMs = player.currentPosition
            delay(80)
        }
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
                Text(stringResource(Res.string.video_preview_cancel), color = Color.White)
            }
            Text(
                text = stringResource(Res.string.video_preview_title),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(
                onClick = { onPrepare(markers.toList()) },
                enabled = true,
            ) {
                Text(stringResource(Res.string.video_preview_prepare), color = Color(0xFF22C55E))
            }
        }

        // Video player
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        if (player.isPlaying) player.pause() else player.play()
                    },
            )
        }

        Spacer(Modifier.height(8.dp))

        // Time display
        Text(
            text = "${formatTime(currentPositionMs)} / ${formatTime(durationMs)}",
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )

        // Seekbar with markers
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Slider(
                value = if (durationMs > 0) currentPositionMs.toFloat() / durationMs else 0f,
                onValueChange = { fraction ->
                    val newPos = (fraction * durationMs).toLong()
                    player.seekTo(newPos)
                    currentPositionMs = newPos
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color(0xFF22C55E),
                    inactiveTrackColor = Color.DarkGray,
                ),
            )
            // Marker dots on seekbar
            markers.forEach { markerMs ->
                if (durationMs > 0) {
                    val fraction = markerMs.toFloat() / durationMs
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .align(Alignment.CenterStart)
                            .padding(start = (fraction * 100).dp), // approximate
                    ) {
                        // Red dot at marker position
                    }
                }
            }
        }

        // Controls: Play/Pause + Mark
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Play/Pause
            Button(
                onClick = { if (player.isPlaying) player.pause() else player.play() },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)),
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
            ) {
                Text(if (isPlaying) "⏸" else "▶", color = Color.White, fontSize = 16.sp)
            }

            Spacer(Modifier.width(24.dp))

            // Mark button
            Button(
                onClick = {
                    if (markers.size < MAX_MARKERS) {
                        val pos = player.currentPosition
                        val isDuplicate = markers.any { kotlin.math.abs(it - pos) < DEDUP_THRESHOLD_MS }
                        if (!isDuplicate) {
                            markers.add(pos)
                            markers.sort()
                        }
                    }
                },
                enabled = markers.size < MAX_MARKERS,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5722)),
            ) {
                Text(stringResource(Res.string.video_preview_mark_count, markers.size, MAX_MARKERS), color = Color.White)
            }
        }

        // Markers list
        if (markers.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(markers.toList()) { markerMs ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF333333))
                            .border(1.dp, Color(0xFFFF5722), RoundedCornerShape(16.dp))
                            .clickable { markers.remove(markerMs) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "${formatTime(markerMs)}  ✕",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val tenths = (ms % 1000) / 100
    return "%d:%02d.%d".format(minutes, seconds, tenths)
}
