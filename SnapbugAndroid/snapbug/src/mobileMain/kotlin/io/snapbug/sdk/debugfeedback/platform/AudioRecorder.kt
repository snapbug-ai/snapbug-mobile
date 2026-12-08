package io.snapbug.sdk.debugfeedback.platform

import androidx.compose.runtime.Composable

/**
 * Platform audio recorder for voice notes in the annotation flow.
 * Returns the file path of the recorded audio on stop.
 */
interface AudioRecorder {
    val isRecording: Boolean
    fun start(): Boolean
    fun stop(): String?
    fun cancel()
}

@Composable
expect fun rememberAudioRecorder(): AudioRecorder
