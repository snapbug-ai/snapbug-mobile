package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin

/**
 * Uploads a recorded voice note to the inspector and returns the transcribed text.
 *
 * All speech recognition runs on the inspector (Whisper on the local daemon) — the SDK
 * only records the audio, ships it, and waits. This keeps recognition off the device and
 * out of Snapbug's servers (the daemon calls the provider itself).
 */
internal object VoiceTranscriber {

    /**
     * @return the recognized text (may be blank if the recording had no speech).
     * @throws IllegalStateException if the SDK isn't initialised, the inspector isn't
     *   reachable, transcription is unavailable, or it times out.
     */
    suspend fun transcribe(audioPath: String): String {
        val plugin = Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class)
            ?: throw IllegalStateException("Snapbug not initialised")
        return plugin.requestVoiceTranscript(audioPath, generateTaskId())
    }
}

/** Appends a transcribed voice note to the existing description, keeping any typed text. */
internal fun appendTranscript(current: String, transcript: String): String =
    if (current.isBlank()) transcript else "$current\n$transcript"
