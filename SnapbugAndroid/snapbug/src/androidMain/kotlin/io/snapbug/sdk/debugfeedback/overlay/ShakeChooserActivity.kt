package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity
import io.snapbug.sdk.debugfeedback.issues.IssuesActivity
import io.snapbug.sdk.debugfeedback.sheet.ShakeChoice
import io.snapbug.sdk.debugfeedback.sheet.ShakeChooserSheet
import io.snapbug.sdk.debugfeedback.sheet.connectLinkLabel
import io.snapbug.sdk.debugfeedback.sheet.keepsShakeScreenshot
import io.snapbug.sdk.debugfeedback.sheet.returnsToShakeChooser
import io.snapbug.sdk.debugfeedback.sheet.rememberSdkSheetTheme
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import io.snapbug.sdk.pairing.LobbyPresence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * What a shake opens: the screenshot is already taken (by [FloatingBubbleService]), and this
 * transparent screen asks what to do with it. Screenshot → the usual report sheet
 * ([AnnotationActivity]) with that frame; Video → screen recording, the same start as the sheet's
 * «Record video»; Issues → [IssuesActivity]; Connect (only while not connected) → [RoomCodeActivity],
 * the same screen as the sheet's Connect link, over the chooser, which stays for the next choice;
 * Ask AI (only while connected) → [AskAiActivity]. Dismissing it drops the screenshot.
 */
internal class ShakeChooserActivity : ComponentActivity(), SnapbugOwnUi {

    private var taskId = ""
    private var screenshotPath = ""
    private var chosen: ShakeChoice? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: run { finish(); return }
        screenshotPath = intent.getStringExtra(EXTRA_SCREENSHOT_PATH) ?: run { finish(); return }
        if (!File(screenshotPath).exists()) { finish(); return }
        setContent {
            // Same live state as the report sheet's link row (rememberSdkSheetExtras).
            val connectionFlow: StateFlow<SnapbugConnectionState?> = remember {
                runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
            }
            val connection by connectionFlow.collectAsState()
            val lobbyFlow: StateFlow<LobbyPresence?> = remember {
                runCatching { Snapbug.instance?.lobbyPresence }.getOrNull() ?: MutableStateFlow(null)
            }
            val lobby by lobbyFlow.collectAsState()
            val manualPairing = runCatching { Snapbug.instance?.hasManualPairing }.getOrNull() == true
            SnapbugSdkTheme {
                ShakeChooserSheet(
                    onChoice = ::onChoice,
                    onDismiss = { finish() },
                    connected = connection is SnapbugConnectionState.Connected,
                    connectLabel = connectLinkLabel(lobby, manualPairing),
                    theme = rememberSdkSheetTheme(),
                )
            }
        }
    }

    private fun onChoice(choice: ShakeChoice) {
        if (chosen != null) return
        when (choice) {
            ShakeChoice.SCREENSHOT -> AnnotationActivity.launch(this, taskId, screenshotPath)
            ShakeChoice.VIDEO -> {
                // The bubble is the only Stop on screen and needs the overlay permission — the same
                // check as the sheet's «Record video». The chooser stays; back from settings, tap again.
                if (!OverlayPermissionHelper.canDrawOverlays(this)) {
                    Toast.makeText(this, Strings.recordNeedsOverlayPermission, Toast.LENGTH_LONG).show()
                    OverlayPermissionHelper.requestOverlayPermission(this)
                    return
                }
                FloatingBubbleService.startRecording(this)
            }
            ShakeChoice.ISSUES -> IssuesActivity.launch(this)
            ShakeChoice.CONNECT -> RoomCodeActivity.launch(this)
            ShakeChoice.ASK_AI -> AskAiActivity.launch(this)
        }
        // Connect opens on top of the chooser in its task (startSdkScreen), and so does the QR
        // scanner it hands over to: closing either lands back here, now connected.
        if (returnsToShakeChooser(choice)) return
        chosen = choice
        finish()
    }

    override fun onDestroy() {
        if (isFinishing && !keepsShakeScreenshot(chosen) && screenshotPath.isNotEmpty()) {
            File(screenshotPath).delete()
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_TASK_ID = "task_id"
        private const val EXTRA_SCREENSHOT_PATH = "screenshot_path"

        /** Own task like the report sheet, so a chooser left in a hidden task is replaced, not reused. */
        fun launch(context: Context, taskId: String, screenshotPath: String) {
            val intent = Intent(context, ShakeChooserActivity::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_SCREENSHOT_PATH, screenshotPath)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
        }
    }
}
