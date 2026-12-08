package io.snapbug.sdk.debugfeedback.platform

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

actual class ScreenRecorder(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val outputFile: File,
    private val maxDurationMs: Int = 120_000,
) {
    private var recorder: MediaRecorder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var started = false

    private val _isRecording = MutableStateFlow(false)
    actual val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            runCatching { stopInternal() }
        }
    }

    actual suspend fun start(): Boolean {
        if (started) return true
        val metrics = displayMetrics()
        val width = ((metrics.widthPixels / 2) / 2) * 2
        val height = ((metrics.heightPixels / 2) / 2) * 2
        val density = metrics.densityDpi

        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else MediaRecorder()

        val prepared = withContext(Dispatchers.IO) {
            try {
                val hasAudioPermission = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasAudioPermission) {
                    rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                rec.setOutputFile(outputFile.absolutePath)
                rec.setVideoEncodingBitRate(3_000_000)
                rec.setVideoFrameRate(24)
                rec.setVideoSize(width, height)
                rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (hasAudioPermission) {
                    rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    rec.setAudioSamplingRate(44100)
                    rec.setAudioEncodingBitRate(128_000)
                }
                rec.setMaxDuration(maxDurationMs)
                rec.setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                        stopInternal()
                    }
                }
                rec.setOnErrorListener { _, _, _ -> stopInternal() }
                rec.prepare()
                true
            } catch (e: Exception) {
                android.util.Log.e("ScreenRecorder", "MediaRecorder prepare failed", e)
                rec.release()
                false
            }
        }
        if (!prepared) return false

        return withContext(Dispatchers.Main) {
            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
            mediaProjection.registerCallback(projectionCallback, mainHandler)
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "SnapbugRecorder", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                rec.surface, null, null,
            )
            try {
                rec.start()
            } catch (e: Exception) {
                android.util.Log.e("ScreenRecorder", "MediaRecorder start failed", e)
                virtualDisplay?.release(); virtualDisplay = null; rec.release()
                return@withContext false
            }
            recorder = rec
            started = true
            _isRecording.value = true
            true
        }
    }

    actual suspend fun stop(): String? = withContext(Dispatchers.IO) {
        stopInternal()
        if (outputFile.exists() && outputFile.length() > 0) outputFile.absolutePath else null
    }

    private fun stopInternal() {
        if (!started) return
        started = false
        _isRecording.value = false
        try {
            recorder?.stop()
        } catch (e: Exception) {
            android.util.Log.w("ScreenRecorder", "MediaRecorder stop failed, deleting output", e)
            runCatching { outputFile.delete() }
        }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        runCatching { mediaProjection.unregisterCallback(projectionCallback) }
    }

    actual fun release() {
        stopInternal()
        runCatching { mediaProjection.stop() }
    }

    @Suppress("DEPRECATION")
    private fun displayMetrics(): DisplayMetrics {
        val m = DisplayMetrics()
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(m)
        return m
    }
}
