package io.snapbug.sdk.debugfeedback.video

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import java.io.File

internal class ScreenRecorder(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val outputFile: File,
    private val maxDurationMs: Int = 120_000,
    private val onMaxDurationReached: () -> Unit = {},
    private val onError: (Int, Int) -> Unit = { _, _ -> },
) {
    private var recorder: MediaRecorder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var started = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            runCatching { this@ScreenRecorder.stop() }
        }
    }

    fun start(): Boolean {
        if (started) return true
        val metrics = displayMetrics()
        val width = ((metrics.widthPixels / 2) / 2) * 2
        val height = ((metrics.heightPixels / 2) / 2) * 2
        val density = metrics.densityDpi

        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else MediaRecorder()

        // Mic is opportunistic: without the runtime permission `prepare()` throws and the
        // whole recording dies. A silent video still documents the bug — no video does not.
        val hasAudio = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasAudio) Log.w(TAG, "RECORD_AUDIO not granted — recording without an audio track")

        try {
            if (hasAudio) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setOutputFile(outputFile.absolutePath)
            rec.setVideoEncodingBitRate(3_000_000)
            rec.setVideoFrameRate(24)
            rec.setVideoSize(width, height)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (hasAudio) {
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioSamplingRate(44100)
                rec.setAudioEncodingBitRate(128_000)
            }
            rec.setMaxDuration(maxDurationMs)
            rec.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onMaxDurationReached()
            }
            rec.setOnErrorListener { _, what, extra -> onError(what, extra) }
            rec.prepare()
        } catch (e: Exception) {
            Log.e(TAG, "MediaRecorder prepare failed", e)
            rec.release()
            return false
        }

        mediaProjection.registerCallback(projectionCallback, null)
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "SnapbugDebugFeedback", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null,
        )
        try {
            rec.start()
        } catch (e: Exception) {
            Log.e(TAG, "MediaRecorder start failed", e)
            virtualDisplay?.release(); virtualDisplay = null; rec.release()
            return false
        }
        recorder = rec; started = true
        return true
    }

    fun stop() {
        if (!started) return; started = false
        val rec = recorder
        runCatching { rec?.stop() }
        runCatching { rec?.reset() }
        runCatching { rec?.release() }
        recorder = null
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        runCatching { mediaProjection.unregisterCallback(projectionCallback) }
    }

    fun release() { stop(); runCatching { mediaProjection.stop() } }

    @Suppress("DEPRECATION")
    private fun displayMetrics(): DisplayMetrics {
        val m = DisplayMetrics()
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(m)
        return m
    }

    companion object { private const val TAG = "SnapbugDebugFeedback" }
}
