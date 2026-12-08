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
     * Второй подписчик — сервис пузыря ([io.snapbug.sdk.debugfeedback.overlay.ActivityRecordingStrategy]).
     * Раньше он делил один [listener] с [RecorderActivity]: экран записи, подписавшись, вытеснял
     * сервис, а закрывшись после старта — обнулял слот, так что о стопе и о лимите длительности
     * пузырь не узнавал вовсе и сбрасывал «запись» сам, не дожидаясь, остановлена ли она.
     */
    @Volatile private var observer: ((Event) -> Unit)? = null

    fun attachRecorder(rec: ScreenRecorder) = synchronized(lock) { recorder = rec }
    fun attachOutputFile(file: File) { outputFile = file }
    fun currentRecorder(): ScreenRecorder? = synchronized(lock) { recorder }
    fun setListener(cb: ((Event) -> Unit)?) { listener = cb }
    fun setObserver(cb: ((Event) -> Unit)?) { observer = cb }

    /**
     * Снять слушателя, только если это всё ещё [cb]: экран, закрытый после того, как новый
     * экран записи уже подписался, не должен отписать его (тот так и не узнал бы о стопе).
     */
    fun clearListener(cb: (Event) -> Unit) = synchronized(lock) { if (listener === cb) listener = null }

    fun notifyStopped() {
        val rec = synchronized(lock) { val r = recorder; recorder = null; r }
        rec?.release()
        listener?.invoke(Event.Stopped)
        observer?.invoke(Event.Stopped)
    }

    /**
     * Лимит длительности: остановить запись должен кто-то один. Живой экран записи сам шлёт стоп
     * (и сервис узнает о нём через [Event.Stopped]); без экрана — сервис пузыря.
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
        // Экран сам показал ошибку — сервису достаточно знать, что записи больше нет.
        observer?.invoke(if (screen != null) Event.Stopped else Event.Error(message))
    }
}
