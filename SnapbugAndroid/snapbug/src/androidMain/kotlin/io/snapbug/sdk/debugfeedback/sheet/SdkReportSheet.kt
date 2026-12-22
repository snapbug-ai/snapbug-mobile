package io.snapbug.sdk.debugfeedback.sheet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import io.snapbug.annotation.ReportSheetExtras
import io.snapbug.annotation.ReportSheetIcons
import io.snapbug.annotation.ReportSheetLink
import io.snapbug.annotation.ReportSheetMic
import io.snapbug.annotation.ReportSheetRecordVideo
import io.snapbug.annotation.ReportSheetRunOptions
import io.snapbug.annotation.ReportSheetShake
import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.R
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.flow.FlowDecisions
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity
import io.snapbug.sdk.debugfeedback.issues.IssuesActivity
import io.snapbug.sdk.debugfeedback.overlay.RoomCodeActivity
import io.snapbug.sdk.pairing.LobbyPresence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Full-SDK wiring around the shared report sheet ([io.snapbug.annotation.ReportSheet], module
 * `:annotation`): texts from [Strings] and the slots: the shake toggle and the
 * "Tasks" / "Ask AI" / "Connect" links. Shared by the sheet with a
 * screenshot ([io.snapbug.sdk.debugfeedback.overlay.AnnotationActivity]) and the one with a video
 * ([io.snapbug.sdk.debugfeedback.video.RecorderActivity]). Links ([sheetLinks]) and texts
 * ([sdkSheetStrings]) are shared with iOS, mobileMain `SheetModel.kt`.
 *
 * Full-SDK sheet slots. [recordVideo] and [mic] belong to the screenshot sheet; shake and links
 * are the same for both. Links open SDK screens on top of the sheet, so on return the person sees it
 * with the same text and marks.
 */
@Composable
internal fun rememberSdkSheetExtras(
    recordVideo: ReportSheetRecordVideo? = null,
    mic: ReportSheetMic? = null,
    videoAttached: String? = null,
    runOptions: ReportSheetRunOptions? = null,
): ReportSheetExtras {
    val context = LocalContext.current
    val connectionFlow: StateFlow<SnapbugConnectionState?> = remember {
        runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    }
    val connection by connectionFlow.collectAsState()
    val lobbyFlow: StateFlow<LobbyPresence?> = remember {
        runCatching { Snapbug.instance?.lobbyPresence }.getOrNull() ?: MutableStateFlow(null)
    }
    val lobby by lobbyFlow.collectAsState()
    // Read per recomposition: a manual pairing change always moves the connection state too.
    val manualPairing = runCatching { Snapbug.instance?.hasManualPairing }.getOrNull() == true
    val pending by FlowDecisions.pending.collectAsState()
    val shake = remember { SnapbugDebugFeedbackSdk.shakeController() }
    var shakeOn by remember { mutableStateOf(shake.isToggleEnabled()) }

    val links = sheetLinks(connected = connection is SnapbugConnectionState.Connected).map { link ->
        when (link) {
            SheetLink.ISSUES -> ReportSheetLink(Strings.menuIssues, badge = pending.size, kind = link.kind) { IssuesActivity.launch(context) }
            SheetLink.ASK_AI -> ReportSheetLink(Strings.menuAskAi, kind = link.kind) { AskAiActivity.launch(context) }
            SheetLink.CONNECT -> ReportSheetLink(connectLinkLabel(lobby, manualPairing), kind = link.kind) { RoomCodeActivity.launch(context) }
        }
    }
    return ReportSheetExtras(
        icons = ReportSheetIcons(
            close = painterResource(R.drawable.snapbug_ic_close),
            mic = painterResource(R.drawable.snapbug_ic_mic),
            stop = painterResource(R.drawable.snapbug_ic_stop),
            video = painterResource(R.drawable.snapbug_ic_record),
            issues = painterResource(R.drawable.snapbug_ic_clipboard),
            askAi = painterResource(R.drawable.snapbug_ic_bot),
            connect = painterResource(R.drawable.snapbug_ic_link),
        ),
        closeDescription = Strings.menuClose,
        recordVideo = recordVideo,
        mic = mic,
        videoAttached = videoAttached,
        // The host may have disabled shake (OverlayMode.FAB/NONE, config): then there is no toggle either.
        shake = if (shake.isAvailable()) {
            ReportSheetShake(Strings.sheetShake, shakeOn) { on ->
                shake.setToggleEnabled(on)
                shakeOn = on
                // Shake is off, so the bubble becomes the permanent entry point (bubbleShownWhenIdle);
                // it can't be drawn without "draw over apps", so ask now.
                (context as? android.app.Activity)?.let(SnapbugDebugFeedbackSdk::onShakeToggleChanged)
            }
        } else {
            null
        },
        links = links,
        runOptions = runOptions,
    )
}

/** Host sheet theme: `debugFeedback { sheetTheme }`, else `<meta-data>`, else graphite. */
@Composable
internal fun rememberSdkSheetTheme(): ReportSheetTheme {
    val context = LocalContext.current
    return remember { SnapbugDebugFeedbackSdk.resolvedSheetTheme(context) }
}
