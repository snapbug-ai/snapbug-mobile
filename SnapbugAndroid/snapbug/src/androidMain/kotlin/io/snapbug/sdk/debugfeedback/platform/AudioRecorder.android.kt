package io.snapbug.sdk.debugfeedback.platform

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import io.snapbug.sdk.debugfeedback.internal.Strings
import java.io.File

private const val TAG = "SnapbugAudioRecorder"

@Composable
actual fun rememberAudioRecorder(): AudioRecorder {
    val context = LocalContext.current
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micGranted = granted
        if (!granted) {
            Toast.makeText(context, Strings.micPermissionDenied, Toast.LENGTH_SHORT).show()
        }
    }

    val recorder = remember {
        AndroidAudioRecorder(
            contextProvider = { context },
            requestPermission = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            isPermissionGranted = { micGranted },
        )
    }

    DisposableEffect(Unit) {
        onDispose { recorder.cancel() }
    }

    return recorder
}

private class AndroidAudioRecorder(
    private val contextProvider: () -> android.content.Context,
    private val requestPermission: () -> Unit,
    private val isPermissionGranted: () -> Boolean,
) : AudioRecorder {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    override var isRecording: Boolean by mutableStateOf(false)
        private set

    @Suppress("DEPRECATION")
    override fun start(): Boolean {
        if (recorder != null) return true
        if (!isPermissionGranted()) {
            requestPermission()
            return false
        }
        val context = contextProvider()
        val dir = File(context.cacheDir, "snapbug-recorder-audio").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val r = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create MediaRecorder", t)
            return false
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
            isRecording = true
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start MediaRecorder", t)
            runCatching { r.release() }
            false
        }
    }

    override fun stop(): String? {
        val r = recorder ?: return null
        val file = outputFile
        try { r.stop() } catch (t: Throwable) { Log.w(TAG, "MediaRecorder.stop threw", t) }
        runCatching { r.release() }
        recorder = null
        outputFile = null
        isRecording = false
        return file?.absolutePath
    }

    override fun cancel() {
        val path = stop()
        path?.let { File(it).takeIf { f -> f.exists() }?.delete() }
    }
}
