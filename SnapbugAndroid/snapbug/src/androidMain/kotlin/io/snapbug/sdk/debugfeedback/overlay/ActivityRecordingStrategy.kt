package io.snapbug.sdk.debugfeedback.overlay

import android.app.Service
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.video.RecorderActivity
import io.snapbug.sdk.debugfeedback.video.RecordingForegroundService
import io.snapbug.sdk.debugfeedback.video.RecordingSession

/**
 * Recording strategy that delegates to [RecorderActivity] and [RecordingSession].
 *
 * Start launches the RecorderActivity (which requests MediaProjection permission
 * and starts [RecordingForegroundService]). Stop opens a fresh RecorderActivity that stops the
 * recording and shows the video sheet — when the service may open screens at all. The service
 * learns that the recording really stopped from [RecordingSession] ([RecordingEvent.Stopped]),
 * not from having asked.
 */
internal class ActivityRecordingStrategy : RecordingStrategy {

    private var eventListener: ((RecordingEvent) -> Unit)? = null

    override fun start(service: Service) {
        val ctx = SnapbugDebugFeedbackSdk.currentActivity() ?: service.applicationContext
        RecorderActivity.launch(ctx)
    }

    /**
     * Стоп из сервиса: тап по пузырю (пузырь рисуется только с «поверх окон» — экран открыть
     * можно) или лимит длительности (приложение могло уйти в фон). Android 10+ не даёт сервису
     * открыть экран из фона без «поверх окон» — запуск молча теряется, а запись шла бы дальше.
     * Тогда запись останавливается сразу, а шторка с видео откроется, когда приложение вернётся.
     * «Стоп» в уведомлениях сюда не ходит: он открывает экран сам ([RecorderActivity.stopIntent]).
     */
    override fun stop(service: Service) {
        if (OverlayPermissionHelper.canDrawOverlays(service) || SnapbugDebugFeedbackSdk.isHostForeground()) {
            service.startActivity(RecorderActivity.stopIntent(service))
        } else {
            runCatching { service.startService(RecordingForegroundService.stopIntent(service)) }
            SnapbugDebugFeedbackSdk.showVideoSheetOnNextResume()
        }
    }

    override fun release() {
        RecordingSession.setObserver(null)
        eventListener = null
    }

    override fun setEventListener(listener: ((RecordingEvent) -> Unit)?) {
        eventListener = listener
        if (listener != null) {
            // Свой слот наблюдателя: слушателя RecordingSession занимает экран записи.
            RecordingSession.setObserver { event ->
                when (event) {
                    RecordingSession.Event.Stopped -> listener(RecordingEvent.Stopped)
                    RecordingSession.Event.MaxDurationReached -> listener(RecordingEvent.MaxDurationReached)
                    is RecordingSession.Event.Error -> listener(RecordingEvent.Error(event.message))
                }
            }
        } else {
            RecordingSession.setObserver(null)
        }
    }
}
