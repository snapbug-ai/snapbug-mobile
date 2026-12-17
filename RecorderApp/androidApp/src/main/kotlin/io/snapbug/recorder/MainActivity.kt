package io.snapbug.recorder

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.auth.handleDeeplinks
import io.snapbug.recorder.auth.SupabaseAuth
import io.snapbug.recorder.capture.IncomingCapture
import io.snapbug.recorder.connection.RecorderSdkConnection
import io.snapbug.recorder.connection.RelayEnvironment
import io.snapbug.recorder.overlay.RecorderBubbleService
import io.snapbug.recorder.report.asReportSaver
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.debugfeedback.issues.IssuesScreen
import io.snapbug.sdk.debugfeedback.platform.ShareManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var shareManager: ShareManager
    private val incoming = MutableStateFlow<IncomingCapture?>(null)
    private val sdkConnection by lazy { RecorderSdkConnection(SnapbugContext(applicationContext)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The UI is dark-only: light bar icons regardless of the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        shareManager = ShareManager(this)
        SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(intent)
        // After process death the restored intent still carries the old capture.
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            App(
                reportSaver = sdkConnection.asReportSaver(),
                incoming = incoming,
                onIncomingConsumed = { incoming.value = null },
                onShareVideo = { path ->
                    // Read off the main thread; ShareManager only takes bytes.
                    lifecycleScope.launch {
                        val bytes = withContext(Dispatchers.IO) { File(path).readBytes() }
                        shareManager.share(
                            bytes,
                            "recorder_${System.currentTimeMillis()}.mp4",
                            "video/mp4",
                            text = getString(R.string.share_video_caption),
                        )
                    }
                },
                // The SDK screen shares the report and screenshot itself, via its own file provider.
                issuesScreen = { onBack -> IssuesScreen(onBack = onBack) },
                connectionState = sdkConnection.state,
                projects = sdkConnection.projects,
                onConnect = { sdkConnection.connectWithInfo(it) },
                onDisconnect = { sdkConnection.disconnect() },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SupabaseAuth.clientOrNull(RelayEnvironment.current)?.handleDeeplinks(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        intent.getByteArrayExtra(RecorderBubbleService.EXTRA_SCREENSHOT_BYTES)?.let {
            intent.removeExtra(RecorderBubbleService.EXTRA_SCREENSHOT_BYTES)
            incoming.value = IncomingCapture.Screenshot(it, takeCapturedApp(intent))
            return
        }
        intent.getStringExtra(RecorderBubbleService.EXTRA_VIDEO_PATH)?.let {
            intent.removeExtra(RecorderBubbleService.EXTRA_VIDEO_PATH)
            incoming.value = IncomingCapture.Video(it, takeCapturedApp(intent))
        }
    }

    private fun takeCapturedApp(intent: Intent): String? =
        intent.getStringExtra(RecorderBubbleService.EXTRA_CAPTURED_APP)
            .also { intent.removeExtra(RecorderBubbleService.EXTRA_CAPTURED_APP) }
}
