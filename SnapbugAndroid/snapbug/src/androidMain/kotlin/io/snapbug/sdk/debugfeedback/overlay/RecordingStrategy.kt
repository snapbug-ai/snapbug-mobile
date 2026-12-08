package io.snapbug.sdk.debugfeedback.overlay

import android.app.Service

/**
 * Strategy for screen recording from the overlay bubble.
 *
 * SDK delegates to RecorderActivity/RecordingSession, while RecorderApp
 * uses MediaProjection + MediaRecorder directly.
 */
interface RecordingStrategy {
    fun start(service: Service)
    fun stop(service: Service)
    fun release()
    fun setEventListener(listener: ((RecordingEvent) -> Unit)?)
}

sealed interface RecordingEvent {
    data object Stopped : RecordingEvent
    data object MaxDurationReached : RecordingEvent
    data class Error(val message: String) : RecordingEvent
    data class Completed(val videoPath: String) : RecordingEvent
}
