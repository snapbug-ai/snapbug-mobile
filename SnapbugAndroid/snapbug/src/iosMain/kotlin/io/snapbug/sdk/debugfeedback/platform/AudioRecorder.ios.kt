@file:OptIn(ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFAudio.setActive
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID

@Composable
actual fun rememberAudioRecorder(): AudioRecorder {
    return remember { IosAudioRecorder() }
}

/**
 * iOS voice-note recorder backed by AVAudioRecorder (m4a/AAC). Recognition is NOT done here —
 * the recording is uploaded to the inspector, which transcribes it with Whisper.
 *
 * The host app must declare `NSMicrophoneUsageDescription` in its Info.plist, otherwise the
 * system kills the app on the first permission prompt.
 */
internal class IosAudioRecorder : AudioRecorder {

    private var recorder: AVAudioRecorder? = null
    private var outputPath: String? = null

    override var isRecording: Boolean by mutableStateOf(false)
        private set

    override fun start(): Boolean {
        if (recorder != null) return true
        val session = AVAudioSession.sharedInstance()

        // Ask for mic access the first time. If it isn't granted yet, bail out — the user will
        // grant it via the system prompt and the next tap will succeed.
        if (session.recordPermission() != AVAudioSessionRecordPermissionGranted) {
            session.requestRecordPermission { }
            return false
        }

        return try {
            session.setCategory(AVAudioSessionCategoryPlayAndRecord, null)
            session.setActive(true, null)

            val path = NSTemporaryDirectory() + "voice_${NSUUID().UUIDString}.m4a"
            val url = NSURL.fileURLWithPath(path)
            val settings = mapOf<Any?, Any?>(
                AVFormatIDKey to kAudioFormatMPEG4AAC,
                AVSampleRateKey to 44100.0,
                AVNumberOfChannelsKey to 1,
            )
            val r = AVAudioRecorder(uRL = url, settings = settings, error = null)
            r.meteringEnabled = true
            if (!r.prepareToRecord() || !r.record()) return false
            recorder = r
            outputPath = path
            isRecording = true
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun stop(): String? {
        val r = recorder ?: return null
        r.stop()
        recorder = null
        isRecording = false
        val path = outputPath
        outputPath = null
        return path
    }

    /** Level 0..1 for the recording indicator: average power, -50 dB and quieter is zero. */
    fun level(): Float {
        if (!isRecording) return 0f
        val r = recorder ?: return 0f
        r.updateMeters()
        val db = r.averagePowerForChannel(0u)
        return ((db + 50f) / 50f).coerceIn(0f, 1f)
    }

    override fun cancel() {
        val path = stop()
        path?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) }
    }
}
