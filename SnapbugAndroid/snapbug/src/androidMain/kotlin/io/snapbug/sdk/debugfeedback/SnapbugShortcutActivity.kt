package io.snapbug.sdk.debugfeedback

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.issues.IssuesActivity
import io.snapbug.sdk.debugfeedback.overlay.RoomCodeActivity
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi

/**
 * Invisible entry point outside the app: the Home Screen app-icon shortcut and the overlay
 * notification's buttons (SNA-271 — with no bubble on screen by default these, besides shake,
 * are how a report starts on an emulator or a tablet). It brings the host's screen forward and,
 * once that is resumed, takes the screenshot → report sheet (or starts recording), then finishes.
 * An Activity rather than the overlay service: since Android 12 a service started from a
 * notification may not open screens itself unless the app can draw overlays, which the default
 * mode no longer needs. Not exported — launched only by the app's own shortcut and notification.
 *
 * [SnapbugOwnUi]: it is not the host's screen, so it must never become the screenshot target.
 */
class SnapbugShortcutActivity : Activity(), SnapbugOwnUi {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.getStringExtra(EXTRA_ENTRY)) {
            ENTRY_RECORD -> SnapbugDebugFeedbackSdk.openFromEntryPoint(this, SnapbugDebugFeedbackSdk.EntryAction.RECORD)
            ENTRY_ISSUES -> IssuesActivity.launch(this)
            ENTRY_CONNECT -> toggleConnection()
            else -> SnapbugDebugFeedbackSdk.openFromEntryPoint(this, SnapbugDebugFeedbackSdk.EntryAction.REPORT)
        }
        finish()
    }

    /** «Подключить» / «Отключить» уведомления: связь есть — разорвать, нет — экран кода. */
    private fun toggleConnection() {
        val snapbug = runCatching { Snapbug.instance }.getOrNull()
        val state = snapbug?.connectionState?.value
        if (state is SnapbugConnectionState.Connected || state is SnapbugConnectionState.Connecting) {
            snapbug.disconnect()
        } else {
            RoomCodeActivity.launch(this)
        }
    }

    internal companion object {
        private const val EXTRA_ENTRY = "io.snapbug.sdk.debugfeedback.EXTRA_ENTRY"
        const val ENTRY_REPORT = "report"
        const val ENTRY_RECORD = "record"
        const val ENTRY_ISSUES = "issues"
        const val ENTRY_CONNECT = "connect"

        fun intent(context: Context, entry: String): Intent =
            Intent(context, SnapbugShortcutActivity::class.java).apply {
                action = "io.snapbug.sdk.debugfeedback.ENTRY.$entry"
                putExtra(EXTRA_ENTRY, entry)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }
}
