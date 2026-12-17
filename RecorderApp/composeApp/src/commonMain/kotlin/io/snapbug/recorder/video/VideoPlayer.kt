package io.snapbug.recorder.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier

@Stable
interface VideoPlayerState {
    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean
    fun togglePlay()
    fun seekTo(ms: Long)
}

@Composable
expect fun rememberVideoPlayerState(path: String): VideoPlayerState

@Composable
expect fun VideoSurface(state: VideoPlayerState, modifier: Modifier = Modifier)
