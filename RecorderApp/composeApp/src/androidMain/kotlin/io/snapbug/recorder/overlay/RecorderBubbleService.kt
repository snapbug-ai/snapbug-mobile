package io.snapbug.recorder.overlay

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import io.snapbug.recorder.R
import io.snapbug.sdk.debugfeedback.overlay.BaseBubbleService
import io.snapbug.sdk.debugfeedback.overlay.BubbleServiceConfig
import io.snapbug.sdk.debugfeedback.overlay.MediaProjectionRecordingStrategy
import io.snapbug.sdk.debugfeedback.overlay.MediaProjectionScreenshotStrategy
import io.snapbug.sdk.debugfeedback.overlay.RecordingStrategy
import io.snapbug.sdk.debugfeedback.overlay.ScreenshotResult
import io.snapbug.sdk.debugfeedback.overlay.ScreenshotStrategy

/**
 * RecorderApp concrete implementation of [BaseBubbleService].
 *
 * Uses MediaProjection for both screenshots (ImageReader) and video recording
 * (MediaRecorder). On Android 14+, a single shared VirtualDisplay is used
 * with surface swapping.
 */
class RecorderBubbleService : BaseBubbleService() {

    private var mediaProjection: MediaProjection? = null
    private var sharedDisplay: VirtualDisplay? = null
    private var screenshotReader: ImageReader? = null

    // ── Config & strategies ─────────────────────────────────────────────

    override fun createConfig() = BubbleServiceConfig(
        channelId = CHANNEL_ID,
        notificationId = NOTIFICATION_ID,
        notificationTitle = "Recorder",
        notificationText = "Tap the bubble for actions",
        notificationIcon = android.R.drawable.ic_menu_camera,
        bubbleIdleColor = BUBBLE_BRAND_GREEN, // bright end of the brand green gradient
        bubbleIdleEmoji = "\uD83D\uDC1E", // legacy default; idle glyph is now Canvas-drawn
        tapWhileRecordingStops = true,
        // Рекордер свёрнут, человек в чужом приложении и видит только пузырь: тап — меню действий.
        tapOpensMenu = true,
        // This service owns the MediaRecorder, mic included — see the manifest entry,
        // which declares `mediaProjection|microphone` to match.
        recordingForegroundServiceTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            null
        },
    )

    override fun createScreenshotStrategy(): ScreenshotStrategy =
        MediaProjectionScreenshotStrategy(
            readerProvider = { screenshotReader },
            displayProvider = { sharedDisplay },
        )

    override fun createRecordingStrategy(): RecordingStrategy =
        MediaProjectionRecordingStrategy(
            displayProvider = { sharedDisplay },
            readerProvider = { screenshotReader },
            displayMetricsProvider = { displayMetrics() },
            cacheDir = { cacheDir },
        )

    override fun onScreenshotCaptured(result: ScreenshotResult) {
        when (result) {
            is ScreenshotResult.Bytes -> {
                val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_SCREENSHOT_BYTES, result.data)
                }
                if (intent != null) startActivity(intent)
            }
            is ScreenshotResult.FilePath -> {
                // Not used in RecorderApp
            }
        }
    }

    override fun onRecordingCompleted(videoPath: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_VIDEO_PATH, videoPath)
        }
        if (intent != null) startActivity(intent)
    }

    override fun actionStart(): String = ACTION_START
    override fun actionStop(): String = ACTION_STOP

    /** Здесь нет шейка и ярлыка SDK: кнопку возвращает «Начать» на главном экране Recorder. */
    override fun overlayHiddenHint(): String = getString(R.string.overlay_hidden_hint)

    override fun onBubbleTapWhileRecording() {
        stopRecording()
    }

    override fun startRecording() {
        if (sharedDisplay == null) {
            Toast.makeText(this, R.string.overlay_projection_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        // The recording strategy handles MediaRecorder setup and surface swapping
        super.startRecording()
    }

    // ── MediaProjection lifecycle ───────────────────────────────────────

    override fun onServiceStartAction(intent: Intent) {
        val resultCode = pendingProjectionResultCode
        val data = pendingProjectionData
        if (resultCode != 0 && data != null) {
            val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mgr.getMediaProjection(resultCode, data) ?: return
            mediaProjection = projection
            pendingProjectionResultCode = 0
            pendingProjectionData = null
            initSharedDisplay(projection)
        }
    }

    override fun onServiceStopAction() {
        stopRecordingIfNeeded()
        releaseSharedDisplay()
        mediaProjection?.stop()
        mediaProjection = null
    }

    override fun onDestroy() {
        stopRecordingIfNeeded()
        releaseSharedDisplay()
        mediaProjection?.stop()
        mediaProjection = null
        super.onDestroy()
    }

    // ── Shared VirtualDisplay ─────────────────────────────────────────────

    private fun initSharedDisplay(projection: MediaProjection) {
        val metrics = displayMetrics()
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        screenshotReader = reader

        val mainHandler = Handler(Looper.getMainLooper())

        // Required on Android 14+ before createVirtualDisplay
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    releaseSharedDisplay()
                }
            }, mainHandler)
        }

        sharedDisplay = projection.createVirtualDisplay(
            "RecorderShared",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null, mainHandler,
        )
    }

    private fun releaseSharedDisplay() {
        runCatching { sharedDisplay?.release() }
        sharedDisplay = null
        runCatching { screenshotReader?.close() }
        screenshotReader = null
    }

    private fun stopRecordingIfNeeded() {
        if (isRecording) {
            stopTimer()
            isRecording = false
        }
    }

    @Suppress("DEPRECATION")
    private fun displayMetrics(): DisplayMetrics {
        val m = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(m)
        return m
    }

    // ── Companion ───────────────────────────────────────────────────────

    companion object {
        private const val CHANNEL_ID = "recorder_overlay"
        private const val NOTIFICATION_ID = 9376

        /** Brand green (`#22C55E`) — bright end of the bubble's idle gradient. */
        private val BUBBLE_BRAND_GREEN = 0xFF22C55E.toInt()

        const val ACTION_START = "io.snapbug.recorder.overlay.START"
        const val ACTION_STOP = "io.snapbug.recorder.overlay.STOP"
        const val EXTRA_SCREENSHOT_BYTES = "screenshot_bytes"
        const val EXTRA_VIDEO_PATH = "video_path"

        var pendingProjectionResultCode: Int = 0
        var pendingProjectionData: Intent? = null
        var pendingToastMessage: String? = null

        fun start(context: Context) {
            val intent = Intent(context, RecorderBubbleService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            val toastMessage = pendingToastMessage ?: return
            pendingToastMessage = null
            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RecorderBubbleService::class.java).apply { action = ACTION_STOP },
            )
        }
    }
}
