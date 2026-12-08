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
        // Каталог отчётов SDK берётся из этого контекста — до запуска хранилища.
        io.snapbug.sdk.debugfeedback.platform.initFileSystem(this)
        startReportsRuntime()
        ensureSnapbugInitialized()
    }

    /**
     * Хранилище и очередь пакетов отчётов SDK. `SnapbugDebugFeedbackSdk.init` здесь не
     * подходит: он требует Activity и вешает на приложение свой таймлайн, шейк и оверлей, а у
     * RecorderApp свой пузырь. `updateConfig` с `enabled = true` запускает только хранилище
     * и очередь (идемпотентно, один раз на процесс); тряска и таймлайн выключены явно.
     * Он же один раз убирает брошенный каталог старых отчётов `filesDir/snapbug_issues`.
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
