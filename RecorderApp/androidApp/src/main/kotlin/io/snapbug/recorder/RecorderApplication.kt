package io.snapbug.recorder

import android.app.Application
import android.util.Log
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedback
import io.snapbug.sdk.startSnapbug
import io.snapbug.sdk.transport.webrtc.WebRtcTransport

class RecorderApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        io.snapbug.recorder.auth.initAuthPrefs(this)
        SnapbugLogger.enabled = true
        Log.d("RecorderApplication", "onCreate")
        // The SDK reports directory comes from this context, so set it before the store starts.
        io.snapbug.sdk.debugfeedback.platform.initFileSystem(this)
        startReportsRuntime()
        ensureSnapbugInitialized()
    }

    /**
     * Store and queue for SDK report packages. `SnapbugDebugFeedbackSdk.init` doesn't fit here: it
     * needs an Activity and attaches its own timeline, shake and overlay, while RecorderApp has its
     * own bubble. `updateConfig` with `enabled = true` starts only the store and the queue
     * (idempotent, once per process); shake and timeline are turned off explicitly.
     * It also removes the abandoned legacy reports directory `filesDir/snapbug_issues` once.
     */
    private fun startReportsRuntime() {
        SnapbugDebugFeedbackSdk.updateConfig(
            DebugFeedbackConfig(
                enabled = true,
                collectTimeline = false,
                shakeToOpen = false,
            ),
        )
    }

    private fun ensureSnapbugInitialized() {
        if (Snapbug.instance != null) {
            Log.d("RecorderApplication", "Snapbug already initialized")
            return
        }
        Log.d("RecorderApplication", "Initializing Snapbug with WebRTC transport")
        startSnapbug(SnapbugContext(applicationContext)) {
            webRtcTransport = WebRtcTransportAdapter(
                WebRtcTransport()
            )
            install(SnapbugDebugFeedback)
        }
        Log.d("RecorderApplication", "Snapbug initialized instance=${Snapbug.instance != null}")
    }
}
