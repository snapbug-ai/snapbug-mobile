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
 * Обвязка полного SDK вокруг общей шторки отчёта ([io.snapbug.annotation.ReportSheet], модуль
 * `:annotation`): тексты из [Strings] и слоты, которые заменили меню пузыря (SNA-268) —
 * переключатель шейка и ссылки «Задачи» / «Спросить AI» / «Подключить». Общая для шторки со
 * скриншотом ([io.snapbug.sdk.debugfeedback.overlay.AnnotationActivity]) и с видео
 * ([io.snapbug.sdk.debugfeedback.video.RecorderActivity]). Ссылки ([sheetLinks]) и тексты
 * ([sdkSheetStrings]) — общие с iOS, mobileMain `SheetModel.kt`.
 *
 * Слоты шторки полного SDK. [recordVideo] и [mic] — у шторки со скриншотом; шейк и ссылки
 * одинаковы у обеих. Ссылки открывают экраны SDK поверх шторки — вернувшись, человек видит её
 * с тем же текстом и отметками.
 */
@Composable
internal fun rememberSdkSheetExtras(
    recordVideo: ReportSheetRecordVideo? = null,
    mic: ReportSheetMic? = null,
    videoAttached: String? = null,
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
        // Хост мог запретить шейк (OverlayMode.FAB/NONE, конфиг) — тогда и переключателя нет.
        shake = if (shake.isAvailable()) {
            ReportSheetShake(Strings.sheetShake, shakeOn) { on ->
                shake.setToggleEnabled(on)
                shakeOn = on
                // Шейк выключен — пузырь становится постоянным входом (bubbleShownWhenIdle);
                // без «поверх окон» его не нарисовать — спросить сейчас.
                (context as? android.app.Activity)?.let(SnapbugDebugFeedbackSdk::onShakeToggleChanged)
            }
        } else {
            null
        },
        links = links,
    )
}

/** Тема шторки хоста (SNA-272): `debugFeedback { sheetTheme }`, иначе `<meta-data>`, иначе графит. */
@Composable
internal fun rememberSdkSheetTheme(): ReportSheetTheme {
    val context = LocalContext.current
    return remember { SnapbugDebugFeedbackSdk.resolvedSheetTheme(context) }
}
