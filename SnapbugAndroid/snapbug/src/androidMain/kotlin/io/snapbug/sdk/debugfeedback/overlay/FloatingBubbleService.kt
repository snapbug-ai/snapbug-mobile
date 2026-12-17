package io.snapbug.sdk.debugfeedback.overlay

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.SnapbugShortcutActivity
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.video.RecorderActivity
import io.snapbug.sdk.debugfeedback.video.RecordingSession
import io.snapbug.tokens.SnapbugColors
import androidx.compose.ui.graphics.toArgb

/**
 * SDK implementation of [BaseBubbleService].
 *
 * Uses Activity-based screenshot capture (PixelCopy) and delegates video recording to
 * [RecorderActivity]/[RecordingSession]. A tap on the bubble opens the report sheet
 * ([AnnotationActivity]) over a fresh screenshot; a tap while recording stops the recording and
 * [RecorderActivity] shows the same sheet with the video.
 *
 * By default the bubble is drawn only while recording ([SnapbugDebugFeedbackSdk.alwaysShowBubble]
 * keeps it up always). The service still runs for the notification, whose buttons open screens
 * through [SnapbugShortcutActivity] (see [notificationActionIntent]).
 *
 * Start / stop via the [Companion] helpers:
 * ```
 * FloatingBubbleService.start(context)
 * FloatingBubbleService.stop(context)
 * ```
 */
internal class FloatingBubbleService : BaseBubbleService() {

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun createConfig() = BubbleServiceConfig(
        channelId = CHANNEL_ID,
        legacyChannelId = LEGACY_CHANNEL_ID,
        notificationId = NOTIFICATION_ID,
        notificationTitle = Strings.bubbleNotificationTitle,
        notificationText = Strings.bubbleNotificationText,
        notificationIcon = android.R.drawable.ic_dialog_info,
        bubbleIdleColor = SnapbugColors.primaryContainer.toArgb(),
        bubbleIdleEmoji = "🐞",
    )

    override val alwaysShowBubble: Boolean get() = SnapbugDebugFeedbackSdk.bubbleShownAtRest()

    /**
     * Buttons that open a screen go through [SnapbugShortcutActivity]: since Android 12 a service
     * started by a notification can't open a screen unless the app may draw over other apps.
     * Recording "Stop" goes straight to the recording screen ([RecorderActivity.stopIntent]): from
     * the service the video sheet would not open with the app in the background, and the recording
     * would keep going.
     */
    override fun notificationActionIntent(action: String): PendingIntent {
        if (action == ACTION_NOTIFICATION_RECORD && isRecording) {
            return PendingIntent.getActivity(
                this,
                STOP_REQUEST_CODE,
                RecorderActivity.stopIntent(this),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val entry = when (action) {
            ACTION_NOTIFICATION_SCREENSHOT -> SnapbugShortcutActivity.ENTRY_REPORT
            ACTION_NOTIFICATION_RECORD -> SnapbugShortcutActivity.ENTRY_RECORD
            ACTION_NOTIFICATION_BUG_REPORT -> SnapbugShortcutActivity.ENTRY_ISSUES
            ACTION_NOTIFICATION_CONNECT -> SnapbugShortcutActivity.ENTRY_CONNECT
            else -> null
        } ?: return super.notificationActionIntent(action)
        return PendingIntent.getActivity(
            this,
            action.hashCode(),
            SnapbugShortcutActivity.intent(this, entry),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Tapping the notification acts as the "Screenshot" button (Samsung hides the 4th and 5th
     * buttons); while recording, as "Stop".
     */
    override fun notificationContentIntent(): PendingIntent =
        notificationActionIntent(if (isRecording) ACTION_NOTIFICATION_RECORD else ACTION_NOTIFICATION_SCREENSHOT)

    override fun createScreenshotStrategy(): ScreenshotStrategy = ActivityScreenshotStrategy()

    override fun createRecordingStrategy(): RecordingStrategy = ActivityRecordingStrategy()

    override fun onScreenshotCaptured(result: ScreenshotResult) {
        when (result) {
            is ScreenshotResult.FilePath -> {
                AnnotationActivity.launch(this, result.taskId, result.path)
            }
            is ScreenshotResult.Bytes -> {
                Toast.makeText(this, Strings.screenshotCaptured, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_OPEN_CHOOSER) return super.onStartCommand(intent, flags, startId)
        // Not while recording: the chooser would cover the bubble that stops it and end up in the video.
        if (!isRecording) {
            captureScreen { result ->
                when (result) {
                    is ScreenshotResult.FilePath -> ShakeChooserActivity.launch(this, result.taskId, result.path)
                    null -> Toast.makeText(this, Strings.screenshotFailed, Toast.LENGTH_SHORT).show()
                    else -> onScreenshotCaptured(result)
                }
            }
        }
        return START_STICKY
    }

    override fun onRecordingCompleted(videoPath: String) {
        // SDK recording flow is handled entirely by RecorderActivity (stop → video report sheet)
    }

    override fun actionStart(): String = ACTION_START
    override fun actionStop(): String = ACTION_STOP

    override fun stopRecording() {
        if (!isRecording) return
        // There is no recording actually (process recreated, consent not given yet): nothing will
        // confirm the stop, so the bubble goes idle right away.
        val capturing = RecordingSession.currentRecorder() != null
        super.stopRecording()
        // Otherwise the UI resets only on RecordingEvent.Stopped: announcing "no recording" right
        // away is wrong when the stop screen didn't open (background launch blocked) and the
        // recording continues.
        if (!capturing) onRecordingStopped()
    }

    // ── Companion ───────────────────────────────────────────────────────

    companion object {
        private const val CHANNEL_ID = "snapbug_overlay_quiet"
        private const val LEGACY_CHANNEL_ID = "snapbug_debug_feedback_overlay"
        private const val NOTIFICATION_ID = 9375
        private const val STOP_REQUEST_CODE = 9376

        /**
         * Whether screen capture is running right now. A shake while recording does nothing: the
         * sheet would cover the "Stop" bubble and end up in the video itself.
         */
        fun isCapturing(): Boolean = RecordingSession.currentRecorder() != null

        private const val ACTION_START =
            "io.snapbug.sdk.debugfeedback.overlay.START"
        private const val ACTION_STOP =
            "io.snapbug.sdk.debugfeedback.overlay.STOP"

        fun start(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        /** Tell the running (or starting) bubble service to open the report: screenshot → sheet. */
        fun openReport(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = BaseBubbleService.ACTION_OPEN_MENU
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** Shake: screenshot first, then the chooser ([ShakeChooserActivity]) instead of the sheet. */
        fun openChooser(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_OPEN_CHOOSER
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        private const val ACTION_OPEN_CHOOSER = "io.snapbug.sdk.OPEN_SHAKE_CHOOSER"

        /**
         * "Record video" in the report sheet. The sheet opens only from a running service, so the
         * service is already running.
         */
        fun startRecording(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = BaseBubbleService.ACTION_START_RECORDING
            }
            context.startService(intent)
        }

        @Volatile private var running = false

        /**
         * Recording consent was denied: the bubble has already turned red (it enters recording before
         * the dialog) and must be reverted. Only for a live service — in FAB mode there isn't one,
         * and it must not be started just for this.
         */
        fun recordingCancelled(context: Context) {
            if (!running) return
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = BaseBubbleService.ACTION_RECORDING_CANCELLED
            }
            runCatching { context.startService(intent) }
        }
    }
}
