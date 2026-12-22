package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.plugins.debugfeedback.LiveDictationSession
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPluginImpl
import io.snapbug.sdk.plugins.debugfeedback.finishVoiceNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import io.snapbug.sdk.utils.IO

/**
 * Uploads a recorded voice note to the inspector and returns the transcribed text.
 *
 * All speech recognition runs on the inspector — the SDK only records the audio, ships
 * it, and waits. This keeps recognition off the device and out of Snapbug's servers.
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

    /**
     * Opens a live dictation session for a voice note that is about to start recording, or null
     * when there is no connection to the desktop (then the note behaves exactly as before).
     */
    fun startLive(): LiveDictationSession? {
        val snapbug = Snapbug.instance ?: return null
        if (runCatching { snapbug.connectionState.value }.getOrNull() !is SnapbugConnectionState.Connected) return null
        val plugin = snapbug.getPlugin(SnapbugDebugFeedbackPlugin::class) as? SnapbugDebugFeedbackPluginImpl ?: return null
        return LiveDictationSession(
            sessionId = generateTaskId(),
            channel = plugin.dictation,
            parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }

    /** The note's text after Stop: the live final, or the whole file on the inspector. */
    suspend fun finish(live: LiveDictationSession?, audioPath: String, onFallback: () -> Unit = {}): String =
        finishVoiceNote(live, onFallback) { withContext(Dispatchers.IO) { transcribe(audioPath) } }
}

/** Appends a transcribed voice note to the existing description, keeping any typed text. */
internal fun appendTranscript(current: String, transcript: String): String =
    if (current.isBlank()) transcript else "$current\n$transcript"
