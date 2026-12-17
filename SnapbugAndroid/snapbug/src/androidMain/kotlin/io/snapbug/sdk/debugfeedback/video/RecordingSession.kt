package io.snapbug.sdk.debugfeedback.video

import java.io.File

/**
 * Process-local singleton for communication between [RecordingForegroundService]
 * and [RecorderActivity]. All compound operations are synchronized to avoid
 * races between stop/release paths.
 */
internal object RecordingSession {
    sealed interface Event {
        data object Stopped : Event
        data object MaxDurationReached : Event
        data class Error(val message: String) : Event
    }

    private val lock = Any()
    @Volatile var outputFile: File? = null
    @Volatile private var recorder: ScreenRecorder? = null
    @Volatile private var listener: ((Event) -> Unit)? = null

    /**
     * The second subscriber is the bubble service ([io.snapbug.sdk.debugfeedback.overlay.ActivityRecordingStrategy]).
     * It used to share one [listener] with [RecorderActivity]: the recording screen, once subscribed,
     * pushed the service out, and when it closed after the start it cleared the slot, so the bubble
     * never learned about the stop or the duration limit and reset "recording" on its own without
     * waiting to see whether it had actually stopped.
     */
    @Volatile private var observer: ((Event) -> Unit)? = null

    fun attachRecorder(rec: ScreenRecorder) = synchronized(lock) { recorder = rec }
    fun attachOutputFile(file: File) { outputFile = file }
    fun currentRecorder(): ScreenRecorder? = synchronized(lock) { recorder }
    fun setListener(cb: ((Event) -> Unit)?) { listener = cb }
    fun setObserver(cb: ((Event) -> Unit)?) { observer = cb }

    /**
     * Remove the listener only if it is still [cb]: a screen closed after a new recording screen
     * has already subscribed must not unsubscribe it (that one would never learn about the stop).
     */
    fun clearListener(cb: (Event) -> Unit) = synchronized(lock) { if (listener === cb) listener = null }

    fun notifyStopped() {
        val rec = synchronized(lock) { val r = recorder; recorder = null; r }
        rec?.release()
        listener?.invoke(Event.Stopped)
        observer?.invoke(Event.Stopped)
    }

    /**
     * Duration limit: exactly one party must stop the recording. A live recording screen sends the
     * stop itself (and the service learns about it via [Event.Stopped]); without a screen, the
     * bubble service does.
     */
    fun notifyMaxDurationReached() {
        val screen = listener
        if (screen != null) screen(Event.MaxDurationReached) else observer?.invoke(Event.MaxDurationReached)
    }

    fun notifyError(message: String) {
        val rec = synchronized(lock) { val r = recorder; recorder = null; r }
        rec?.release()
        val screen = listener
        screen?.invoke(Event.Error(message))
        // The screen showed the error itself; the service only needs to know the recording is gone.
        observer?.invoke(if (screen != null) Event.Stopped else Event.Error(message))
    }
}
