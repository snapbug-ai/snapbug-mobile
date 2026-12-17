package io.snapbug.sdk.debugfeedback.internal

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import io.snapbug.annotation.voiceLevelFromAmplitude
import java.io.File

private const val TAG = "SnapbugDebugFeedback"

/**
 * Thin wrapper around [MediaRecorder] for Phase 1 voice notes. Records mono
 * AAC into an .m4a file inside the Snapbug cache dir. Only one recording may
 * be active at a time.
 */
internal class AudioRecorderHelper {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean get() = recorder != null

    /**
     * Starts a new recording. Returns the target file on success.
     */
    @Suppress("DEPRECATION")
    fun start(context: Context, taskId: String): File? {
        if (recorder != null) return outputFile
        val dir = File(context.cacheDir, "snapbug-debug-feedback").apply { mkdirs() }
        val file = File(dir, "$taskId.m4a")
        val r = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create MediaRecorder", t)
            return null
        }
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(96_000)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            outputFile = file
            file
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start MediaRecorder", t)
            runCatching { r.release() }
            // prepare() may already have created an empty file — without a recording nobody needs it.
            runCatching { file.delete() }
            recorder = null
            outputFile = null
            null
        }
    }

    /**
     * Stops the current recording. Returns the produced file (may be empty
     * if recording failed).
     */
    fun stop(): File? {
        val r = recorder ?: return null
        val file = outputFile
        try {
            r.stop()
        } catch (t: Throwable) {
            Log.w(TAG, "MediaRecorder.stop threw", t)
        }
        runCatching { r.release() }
        recorder = null
        outputFile = null
        return file
    }

    /**
     * Volume peak since the previous call, 0..1 — for the live recording graph (SNA-272). Log scale
     * ([voiceLevelFromAmplitude], shared with iOS): linear amplitude sits near zero almost all the time.
     */
    fun level(): Float {
        val amplitude = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        return voiceLevelFromAmplitude(amplitude)
    }

    /** Cancel recording and delete partial file. */
    fun cancel() {
        stop()?.let { it.takeIf { it.exists() }?.delete() }
    }
}
