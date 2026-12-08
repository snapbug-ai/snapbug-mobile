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
 * SDK concrete implementation of [BaseBubbleService].
 *
 * Uses Activity-based screenshot capture (PixelCopy) and delegates video
 * recording to [RecorderActivity]/[RecordingSession]. A tap on the bubble opens the report
 * sheet ([AnnotationActivity]) over the fresh screenshot; a tap while recording stops the
 * recording and [RecorderActivity] shows the same sheet with the video (SNA-268).
 *
 * SNA-271: by default the bubble is drawn only while recording
 * ([SnapbugDebugFeedbackSdk.alwaysShowBubble] keeps it up always). The service still runs for
 * the notification — its Screenshot / Record / Issues / Connect buttons open screens through
 * [SnapbugShortcutActivity], not through the service (see [notificationActionIntent]).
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
        notificationId = NOTIFICATION_ID,
        notificationTitle = Strings.bubbleNotificationTitle,
        notificationText = Strings.bubbleNotificationText,
        notificationIcon = android.R.drawable.ic_dialog_info,
        bubbleIdleColor = SnapbugColors.primaryContainer.toArgb(), // bright end of idle gradient
        bubbleIdleEmoji = "🐞", // legacy default; idle glyph is now Canvas-drawn
    )

    override val alwaysShowBubble: Boolean get() = SnapbugDebugFeedbackSdk.bubbleShownAtRest()

    /**
     * Кнопки, открывающие экран, — через [SnapbugShortcutActivity]: с Android 12 сервис, запущенный
     * уведомлением, экран открыть не может, если приложению нельзя рисовать поверх окон (а по
     * умолчанию это разрешение больше не нужно). «Стоп» записи — сразу экран записи
     * ([RecorderActivity.stopIntent]): из сервиса экран шторки видео при приложении в фоне не
     * открылся бы, а запись шла бы дальше.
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
     * Тап по уведомлению — то же, что кнопка «Скриншот»: снимок → шторка (Samsung прячет 4-ю и 5-ю
     * кнопки). Во время записи — «Стоп»: снимок посреди записи всё равно не делается.
     */
    override fun notificationContentIntent(): PendingIntent =
        notificationActionIntent(if (isRecording) ACTION_NOTIFICATION_RECORD else ACTION_NOTIFICATION_SCREENSHOT)

    override fun createScreenshotStrategy(): ScreenshotStrategy = ActivityScreenshotStrategy()

    override fun createRecordingStrategy(): RecordingStrategy = ActivityRecordingStrategy()

    override fun onScreenshotCaptured(result: ScreenshotResult) {
        when (result) {
            is ScreenshotResult.FilePath -> {
                // Шторка отчёта над приложением; редактор разметки — по тапу на превью.
                AnnotationActivity.launch(this, result.taskId, result.path)
            }
            is ScreenshotResult.Bytes -> {
                Toast.makeText(this, Strings.screenshotCaptured, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onRecordingCompleted(videoPath: String) {
        // SDK recording flow is handled entirely by RecorderActivity (stop → video report sheet)
    }

    override fun actionStart(): String = ACTION_START
    override fun actionStop(): String = ACTION_STOP

    override fun stopRecording() {
        if (!isRecording) return
        // Записи на самом деле нет (процесс пересоздан, согласие ещё не дано): ждать
        // подтверждения стопа не от кого — пузырь сразу в покой.
        val capturing = RecordingSession.currentRecorder() != null
        super.stopRecording()
        // Иначе UI сбрасывается только по RecordingEvent.Stopped из RecordingSession: раньше
        // пузырь и уведомление объявляли «записи нет» сразу, даже когда экран стопа не
        // открылся (запуск из фона заблокирован) и запись продолжалась.
        if (!capturing) onRecordingStopped()
    }

    override fun onServiceStartAction(intent: Intent) {
        // Reset recording state — if the process was killed during
        // recording, RecordingSession is empty but the bubble might
        // have been recreated by START_STICKY with stale state.
        if (RecordingSession.currentRecorder() == null) {
            isRecording = false
            recordingSeconds = 0
            stopTimer()
        }
    }

    // ── Companion ───────────────────────────────────────────────────────

    companion object {
        private const val CHANNEL_ID = "snapbug_debug_feedback_overlay"
        private const val NOTIFICATION_ID = 9375
        private const val STOP_REQUEST_CODE = 9376

        /**
         * Идёт ли захват экрана прямо сейчас. Шейк во время записи ничего не делает: шторка
         * закрыла бы пузырь-«Стоп» и сама попала бы в видео (iOS так и делает).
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

        /**
         * «Записать видео» в шторке отчёта: запись ведёт пузырь (красный, с таймером, тап —
         * стоп). Шторка открывается только из запущенного сервиса, так что он уже работает.
         */
        fun startRecording(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = BaseBubbleService.ACTION_START_RECORDING
            }
            context.startService(intent)
        }

        @Volatile private var running = false

        /**
         * Согласие на запись отклонено: пузырь уже стал красным (он переходит в запись до
         * диалога), его нужно вернуть. Только живому сервису — в режиме FAB его нет, и
         * запускать его ради этого нельзя.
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
