package io.snapbug.recorder

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import io.snapbug.recorder.broadcast.BroadcastInbox
import io.snapbug.recorder.connection.RecorderSdkConnection
import io.snapbug.recorder.platform.shareFile
import io.snapbug.recorder.report.asReportSaver
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos

fun MainViewController() = ComposeUIViewController {
    // Store and queue for SDK report packages, as RecorderApplication does on Android: without them
    // SnapbugReports refuses every report ("sdk not started"). updateConfig, not init: init attaches
    // the SDK's own bubble and shake, while RecorderApp has its own capture flow.
    remember {
        SnapbugDebugFeedbackIos.updateConfig(
            DebugFeedbackConfig(enabled = true, collectTimeline = false, shakeToOpen = false),
        )
    }
    // One SDK adapter; the SDK starts lazily on the first manual connect (no Application on iOS),
    // so pairing goes over the relay.
    val sdkConnection = remember { RecorderSdkConnection(SnapbugContext()) }
    val inbox = remember { BroadcastInbox() }
    DisposableEffect(inbox) { onDispose { inbox.close() } }
    App(
        reportSaver = remember { sdkConnection.asReportSaver() },
        incoming = inbox.incoming,
        onIncomingConsumed = inbox::consumed,
        onShareVideo = { path -> shareFile(path) },
        issuesScreen = null,
        connectionState = sdkConnection.state,
        projects = sdkConnection.projects,
        onConnect = { info -> sdkConnection.connectWithInfo(info) },
        onDisconnect = { sdkConnection.disconnect() },
        onReadyForNextCapture = inbox::requestNext,
        onLeftHome = inbox::homeHidden,
    )
}
