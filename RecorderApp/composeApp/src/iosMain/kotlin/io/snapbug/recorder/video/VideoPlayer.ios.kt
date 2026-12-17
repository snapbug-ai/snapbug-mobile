package io.snapbug.recorder.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.addPeriodicTimeObserverForInterval
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.removeTimeObserver
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView

private class AvPlayerState(val player: AVPlayer) : VideoPlayerState {
    override var positionMs by mutableLongStateOf(0L)
    override var durationMs by mutableLongStateOf(1L)
    override var isPlaying by mutableStateOf(true)

    @OptIn(ExperimentalForeignApi::class)
    override fun togglePlay() {
        if (player.rate == 0f) {
            val d = player.currentItem?.duration?.let { CMTimeGetSeconds(it) } ?: Double.NaN
            // At the end of the clip, restart from the beginning
            if (!d.isNaN() && CMTimeGetSeconds(player.currentTime()) >= d - 0.05) {
                player.seekToTime(CMTimeMake(0, 1000))
            }
            player.play()
        } else {
            player.pause()
        }
        isPlaying = player.rate != 0f
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun seekTo(ms: Long) {
        player.seekToTime(CMTimeMake(ms, 1000))
        positionMs = ms
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberVideoPlayerState(path: String): VideoPlayerState {
    val state = remember(path) {
        AvPlayerState(AVPlayer(playerItem = AVPlayerItem(uRL = NSURL.fileURLWithPath(path)))).also { it.player.play() }
    }
    DisposableEffect(state) {
        val player = state.player
        val observer = player.addPeriodicTimeObserverForInterval(CMTimeMake(1, 12), null) { time ->
            state.positionMs = (CMTimeGetSeconds(time) * 1000).toLong().coerceAtLeast(0)
            state.isPlaying = player.rate != 0f
            // Duration is NaN until the item is ready
            val d = player.currentItem?.duration?.let { CMTimeGetSeconds(it) } ?: Double.NaN
            if (!d.isNaN() && d > 0) state.durationMs = (d * 1000).toLong().coerceAtLeast(1)
        }
        onDispose {
            player.removeTimeObserver(observer)
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
        }
    }
    return state
}

@OptIn(ExperimentalForeignApi::class)
private class PlayerContainerView(player: AVPlayer) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val playerLayer = AVPlayerLayer.playerLayerWithPlayer(player).apply {
        videoGravity = AVLayerVideoGravityResizeAspect
    }

    init {
        backgroundColor = UIColor.blackColor
        // Rounded corners on the native view; Compose clip does not reach it
        layer.cornerRadius = 9.0
        layer.masksToBounds = true
        layer.addSublayer(playerLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        playerLayer.frame = bounds
        CATransaction.commit()
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun VideoSurface(state: VideoPlayerState, modifier: Modifier) {
    val player = (state as AvPlayerState).player
    UIKitView(
        factory = { PlayerContainerView(player) },
        modifier = modifier,
        // Taps go to Compose so an overlay can own tap-to-toggle
        properties = UIKitInteropProperties(isInteractive = false, isNativeAccessibilityEnabled = false),
    )
}
