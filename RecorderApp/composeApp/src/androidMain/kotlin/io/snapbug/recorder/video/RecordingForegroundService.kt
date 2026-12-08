package io.snapbug.recorder.video

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import io.snapbug.recorder.R
import io.snapbug.sdk.debugfeedback.platform.ScreenRecorder
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RecordingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }

        when (intent.action) {
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, buildNotification())

                val resultCode = pendingResultCode
                val data = pendingResultData
                if (resultCode != 0 && data != null) {
                    val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val projection = mgr.getMediaProjection(resultCode, data) ?: return START_NOT_STICKY
                    pendingResultCode = 0
                    pendingResultData = null

                    val outputFile = File(cacheDir, "recording_${System.currentTimeMillis()}.mp4")
                    val recorder = ScreenRecorder(
                        context = this,
                        mediaProjection = projection,
                        outputFile = outputFile,
                    )
                    currentRecorder = recorder
                    currentOutputPath = outputFile.absolutePath
                    serviceScope.launch { recorder.start() }
                }
            }
            ACTION_STOP -> {
                serviceScope.launch {
                    currentRecorder?.stop()
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            mgr.getNotificationChannel(CHANNEL_ID) == null
        ) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.recording_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setContentTitle(getString(R.string.recording_notification_title))
            .setSmallIcon(android.R.drawable.ic_media_pause)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "recorder_recording"
        private const val NOTIFICATION_ID = 9377
        const val ACTION_START = "io.snapbug.recorder.video.START"
        const val ACTION_STOP = "io.snapbug.recorder.video.STOP"

        var pendingResultCode: Int = 0
        var pendingResultData: Intent? = null
        var currentRecorder: ScreenRecorder? = null
        var currentOutputPath: String? = null

        fun start(context: Context) {
            val intent = Intent(context, RecordingForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RecordingForegroundService::class.java).apply { action = ACTION_STOP },
            )
        }
    }
}
