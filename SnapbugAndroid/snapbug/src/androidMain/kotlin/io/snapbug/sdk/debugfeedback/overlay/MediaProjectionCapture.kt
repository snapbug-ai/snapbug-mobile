package io.snapbug.sdk.debugfeedback.overlay

import android.app.Service
import android.graphics.Bitmap
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File

private const val TAG = "MediaProjectionCapture"

/**
 * Screenshot strategy using MediaProjection + ImageReader.
 *
 * Grabs the latest frame from the shared [ImageReader] surface.
 */
class MediaProjectionScreenshotStrategy(
    private val readerProvider: () -> ImageReader?,
    private val displayProvider: () -> VirtualDisplay?,
) : ScreenshotStrategy {

    override suspend fun capture(service: Service): ScreenshotResult? {
        val reader = readerProvider() ?: return null
        if (displayProvider() == null) return null
        // Brief delay to let the ImageReader receive a fresh frame without the bubble
        delay(200)
        val bytes = grabFrame(reader) ?: return null
        return ScreenshotResult.Bytes(bytes)
    }

    private fun grabFrame(reader: ImageReader): ByteArray? {
        val image = reader.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val width = image.width
            val height = image.height
            val rowPadding = rowStride - pixelStride * width

            val bitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride, height,
                Bitmap.Config.ARGB_8888,
            )
            bitmap.copyPixelsFromBuffer(buffer)

            val cropped = if (rowPadding > 0) {
                Bitmap.createBitmap(bitmap, 0, 0, width, height).also { bitmap.recycle() }
            } else bitmap

            val maxDim = 1280
            val scaled = if (width > maxDim || height > maxDim) {
                val scale = maxDim.toFloat() / maxOf(width, height)
                val sw = (width * scale).toInt()
                val sh = (height * scale).toInt()
                Bitmap.createScaledBitmap(cropped, sw, sh, true).also { cropped.recycle() }
            } else cropped

            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            scaled.recycle()
            stream.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "grabFrame failed", e)
            null
        } finally {
            image.close()
        }
    }
}

/**
 * Recording strategy using MediaProjection + MediaRecorder.
 *
 * Swaps the shared VirtualDisplay surface between ImageReader (idle) and
 * MediaRecorder (recording). On Android 14+, MediaProjection only allows
 * one createVirtualDisplay call, so we use setSurface() to swap.
 */
class MediaProjectionRecordingStrategy(
    private val displayProvider: () -> VirtualDisplay?,
    private val readerProvider: () -> ImageReader?,
    private val displayMetricsProvider: () -> DisplayMetrics,
    private val cacheDir: () -> File,
) : RecordingStrategy {

    private var mediaRecorder: MediaRecorder? = null
    private var recordingOutputPath: String? = null
    private var eventListener: ((RecordingEvent) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main,
    )

    override fun start(service: Service) {
        val display = displayProvider() ?: run {
            eventListener?.invoke(RecordingEvent.Error("MediaProjection not available. Restart overlay."))
            return
        }

        val metrics = displayMetricsProvider()
        val width = ((metrics.widthPixels / 2) / 2) * 2
        val height = ((metrics.heightPixels / 2) / 2) * 2

        val outputFile = File(cacheDir(), "recording_${System.currentTimeMillis()}.mp4")
        recordingOutputPath = outputFile.absolutePath

        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(service)
        } else MediaRecorder()

        scope.launch {
            val prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val hasAudio = service.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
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
                    rec.setMaxDuration(120_000)
                    rec.setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                            handler.post { eventListener?.invoke(RecordingEvent.MaxDurationReached) }
                        }
                    }
                    rec.setOnErrorListener { _, _, _ ->
                        handler.post { eventListener?.invoke(RecordingEvent.Error("MediaRecorder error")) }
                    }
                    rec.prepare()
                    true
                } catch (e: Exception) {
                    Log.e(TAG, "MediaRecorder prepare failed", e)
                    rec.release()
                    false
                }
            }
            if (!prepared) {
                eventListener?.invoke(RecordingEvent.Error("Failed to prepare recording"))
                return@launch
            }

            // Swap shared display surface to MediaRecorder, resize for recording
            display.resize(width, height, metrics.densityDpi)
            display.setSurface(rec.surface)

            try {
                rec.start()
            } catch (e: Exception) {
                Log.e(TAG, "MediaRecorder start failed", e)
                rec.release()
                restoreScreenshotSurface()
                eventListener?.invoke(RecordingEvent.Error("Failed to start recording"))
                return@launch
            }

            mediaRecorder = rec
        }
    }

    override fun stop(service: Service) {
        val rec = mediaRecorder
        mediaRecorder = null

        scope.launch {
            var stopFailed = false
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    rec?.stop()
                } catch (e: Exception) {
                    Log.w(TAG, "MediaRecorder stop failed", e)
                    stopFailed = true
                }
                runCatching { rec?.release() }
            }

            // Restore shared display to screenshot ImageReader surface
            restoreScreenshotSurface()

            val path = recordingOutputPath
            if (path != null && !stopFailed) {
                val file = File(path)
                if (file.exists() && file.length() > 0) {
                    eventListener?.invoke(RecordingEvent.Completed(path))
                } else {
                    eventListener?.invoke(RecordingEvent.Error("Recording file is empty"))
                }
            }
        }
    }

    override fun release() {
        scope.cancel()
        val rec = mediaRecorder
        mediaRecorder = null
        try {
            rec?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "release: stop failed", e)
        }
        runCatching { rec?.release() }
        eventListener = null
    }

    override fun setEventListener(listener: ((RecordingEvent) -> Unit)?) {
        eventListener = listener
    }

    private fun restoreScreenshotSurface() {
        val display = displayProvider() ?: return
        val reader = readerProvider() ?: return
        val metrics = displayMetricsProvider()
        display.resize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        display.setSurface(reader.surface)
    }
}
