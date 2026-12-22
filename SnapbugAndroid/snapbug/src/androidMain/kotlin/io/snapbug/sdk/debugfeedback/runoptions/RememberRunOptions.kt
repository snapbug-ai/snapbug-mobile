package io.snapbug.sdk.debugfeedback.runoptions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import io.snapbug.annotation.ReportSheetRunOptions
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.reports.currentAppInfo
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The "More options" block of a send screen: one [RunOptionsPresenter] plus its current model.
 * While connected it asks the desktop whether this app can be verified on a device; without an
 * answer (or after the connection drops) the block shows the default "On a device".
 */
@Composable
internal fun rememberRunOptions(): Pair<RunOptionsPresenter, ReportSheetRunOptions> {
    val presenter = remember { RunOptionsPresenter() }
    val plugin = remember {
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    val flow = remember(plugin) {
        plugin?.let { p -> FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope) }
    }
    val connectionFlow: StateFlow<SnapbugConnectionState?> = remember {
        runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    }
    val connected = connectionFlow.collectAsState().value is SnapbugConnectionState.Connected
    LaunchedEffect(flow, connected) {
        if (!connected) {
            // An answer from a desktop we are no longer connected to says nothing: back to the default.
            presenter.onAvailability(null)
            return@LaunchedEffect
        }
        val appId = currentAppInfo()?.packageName
        if (flow != null && appId != null) flow.checkVerify(appId, "android")
    }
    LaunchedEffect(flow) {
        flow?.verifyAvailability?.collect(presenter::onAvailability)
    }
    val model by presenter.model.collectAsState()
    return presenter to model
}
