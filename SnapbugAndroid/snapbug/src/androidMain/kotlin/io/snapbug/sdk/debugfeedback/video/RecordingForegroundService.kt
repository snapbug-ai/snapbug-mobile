package io.snapbug.sdk.debugfeedback.video

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.annotation.RequiresApi
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.snapbug.sdk.debugfeedback.internal.Strings
import java.io.File

internal class RecordingForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelfSafely(); return START_NOT_STICKY }
        when (intent.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> handleStop()
            else -> stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, foregroundServiceTypes())
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground failed", t)
            RecordingSession.notifyError("startForeground failed: ${t.message}")
            stopSelfSafely(); return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val outputPath = intent.getStringExtra(EXTRA_OUTPUT_PATH)
        if (resultCode == 0 || data == null || outputPath == null) {
            RecordingSession.notifyError("missing projection data"); stopSelfSafely(); return
        }

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection: MediaProjection? = try {
            mgr.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            RecordingSession.notifyError("getMediaProjection failed: ${t.message}"); stopSelfSafely(); return
        }
        if (projection == null) {
            RecordingSession.notifyError("MediaProjection null"); stopSelfSafely(); return
        }

        val recorder = ScreenRecorder(
            context = applicationContext, mediaProjection = projection, outputFile = File(outputPath),
            onMaxDurationReached = { RecordingSession.notifyMaxDurationReached() },
            onError = { what, extra -> RecordingSession.notifyError("recorder error $what/$extra") },
        )
        if (!recorder.start()) {
            recorder.release(); RecordingSession.notifyError("recorder start failed"); stopSelfSafely(); return
        }
        RecordingSession.attachRecorder(recorder)
        RecordingSession.attachOutputFile(File(outputPath))
    }

    /**
     * The recorder mixes the mic into the video, and mic capture is a while-in-use
     * permission: on Android 14+ the system mutes it unless the foreground service that
     * holds the capture also runs with [ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE].
     * The whole point of screen recording is that the host app is in the background, so
     * without this the track is silent.
     *
     * The microphone bit is added only when RECORD_AUDIO is actually granted — starting a
     * `microphone` FGS without the runtime permission throws SecurityException on API 34+,
     * and [ScreenRecorder] skips the audio source in that case anyway.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun foregroundServiceTypes(): Int {
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return if (micGranted) base or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else base
    }

    private fun handleStop() {
        RecordingSession.currentRecorder()?.stop()
        RecordingSession.notifyStopped()
        stopSelfSafely()
    }

    @Suppress("DEPRECATION")
    private fun stopSelfSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else stopForeground(true)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(NotificationChannel(CHANNEL_ID, Strings.recordingNotificationChannel, NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)

        val stopPI = PendingIntent.getActivity(this, 2,
            RecorderActivity.stopIntent(this), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        return builder
            .setContentTitle(Strings.recordingNotificationTitle)
            .setContentText(Strings.recordingNotificationText)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, Strings.stop, stopPI)
            .build()
    }

    companion object {
        private const val TAG = "SnapbugDebugFeedback"
        private const val CHANNEL_ID = "snapbug_debug_feedback_recording"
        private const val NOTIFICATION_ID = 9374
        const val ACTION_START = "io.snapbug.sdk.debugfeedback.video.START"
        const val ACTION_STOP = "io.snapbug.sdk.debugfeedback.video.STOP"
        const val EXTRA_RESULT_CODE = "io.snapbug.sdk.debugfeedback.video.EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "io.snapbug.sdk.debugfeedback.video.EXTRA_RESULT_DATA"
        const val EXTRA_OUTPUT_PATH = "io.snapbug.sdk.debugfeedback.video.EXTRA_OUTPUT_PATH"

        fun startIntent(ctx: Context, resultCode: Int, data: Intent, outputPath: String) =
            Intent(ctx, RecordingForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_OUTPUT_PATH, outputPath)
            }

        fun stopIntent(ctx: Context) =
            Intent(ctx, RecordingForegroundService::class.java).apply { action = ACTION_STOP }
    }
}
