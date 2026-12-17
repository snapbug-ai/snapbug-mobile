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
     * Stop from the service: a tap on the bubble (the bubble is only drawn with "draw over apps",
     * so the screen can be opened) or the duration limit (the app may be in the background). Android
     * 10+ won't let a service open a screen from the background without "draw over apps": the launch
     * is silently lost while recording goes on. So recording stops at once, and the video sheet
     * opens when the app returns. "Stop" in the notification doesn't come here: it opens the screen itself ([RecorderActivity.stopIntent]).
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
            // Own observer slot: the RecordingSession listener is taken by the recording screen.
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
