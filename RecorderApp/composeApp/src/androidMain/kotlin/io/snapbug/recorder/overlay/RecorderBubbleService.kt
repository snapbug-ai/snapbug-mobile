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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.snapbug.recorder.R
import io.snapbug.recorder.platform.CapturedAppDetector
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
    // The app on screen when the recording started: by its end the user may be elsewhere.
    private var recordingApp: String? = null

    override fun createConfig() = BubbleServiceConfig(
        channelId = CHANNEL_ID,
        legacyChannelId = LEGACY_CHANNEL_ID,
        notificationId = NOTIFICATION_ID,
        notificationTitle = "Recorder",
        notificationText = "Tap the bubble for actions",
        notificationIcon = android.R.drawable.ic_menu_camera,
        bubbleIdleColor = BUBBLE_ACCENT,
        bubbleIdleEmoji = "\uD83D\uDC1E", // unused: the idle glyph is Canvas-drawn
        tapWhileRecordingStops = true,
        // The recorder is minimized and the user sees only the bubble over another app: tap opens the menu.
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
                // Read before our own activity comes forward: it would be the last app resumed then.
                val capturedApp = CapturedAppDetector.foregroundApp(this)
                val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_SCREENSHOT_BYTES, result.data)
                    putExtra(EXTRA_CAPTURED_APP, capturedApp)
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
            putExtra(EXTRA_CAPTURED_APP, recordingApp)
        }
        if (intent != null) startActivity(intent)
    }

    override fun actionStart(): String = ACTION_START
    override fun actionStop(): String = ACTION_STOP

    /** No SDK shake or shortcut here: "Start" on the Recorder home screen brings the bubble back. */
    override fun overlayHiddenHint(): String = getString(R.string.overlay_hidden_hint)

    override fun onBubbleTapWhileRecording() {
        stopRecording()
    }

    override fun startRecording() {
        if (sharedDisplay == null) {
            Toast.makeText(this, R.string.overlay_projection_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        recordingApp = CapturedAppDetector.foregroundApp(this)
        // The recording strategy handles MediaRecorder setup and surface swapping
        super.startRecording()
    }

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

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onDestroy() {
        running = false
        stopRecordingIfNeeded()
        releaseSharedDisplay()
        mediaProjection?.stop()
        mediaProjection = null
        super.onDestroy()
    }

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

    companion object {
        private const val CHANNEL_ID = "recorder_overlay_quiet"
        private const val LEGACY_CHANNEL_ID = "recorder_overlay"
        private const val NOTIFICATION_ID = 9376

        // Same violet as RecorderColors.accent; the service can't read Compose tokens.
        private val BUBBLE_ACCENT = 0xFF8A74EE.toInt()

        const val ACTION_START = "io.snapbug.recorder.overlay.START"
        const val ACTION_STOP = "io.snapbug.recorder.overlay.STOP"
        const val EXTRA_SCREENSHOT_BYTES = "screenshot_bytes"
        const val EXTRA_VIDEO_PATH = "video_path"
        const val EXTRA_CAPTURED_APP = "captured_app"

        /** Observable by Compose: true while the service instance is alive. */
        var running by mutableStateOf(false)
            private set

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
