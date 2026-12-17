package io.snapbug.recorder.video

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private class ExoPlayerState(val player: ExoPlayer) : VideoPlayerState {
    override var positionMs by mutableLongStateOf(0L)
    override var durationMs by mutableLongStateOf(1L)
    override var isPlaying by mutableStateOf(true)

    override fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    override fun seekTo(ms: Long) {
        player.seekTo(ms)
        positionMs = ms
    }
}

@Composable
actual fun rememberVideoPlayerState(path: String): VideoPlayerState {
    val context = LocalContext.current
    val state = remember(path) {
        ExoPlayerState(
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse("file://$path")))
                prepare()
                playWhenReady = true
            },
        )
    }

    DisposableEffect(state) {
        val player = state.player
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    state.durationMs = player.duration.coerceAtLeast(1)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                state.isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(state) {
        while (true) {
            state.positionMs = state.player.currentPosition
            delay(80)
        }
    }
    return state
}

@Composable
actual fun VideoSurface(state: VideoPlayerState, modifier: Modifier) {
    val player = (state as ExoPlayerState).player
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = false
            }
        },
        modifier = modifier,
    )
}
