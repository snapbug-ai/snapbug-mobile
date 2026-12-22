package io.snapbug.sdk.debugfeedback.runoptions

import io.snapbug.annotation.ReportSheetRunOptions
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.reports.currentAppInfo
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The "More options" block of an iOS send screen, the twin of Android `rememberRunOptions`: while
 * connected it asks the desktop whether this app can be verified on a device and feeds the answer to
 * [presenter]; without an answer (or after the connection drops) the block shows the default
 * "On a device". Every model change goes to [onModel]. Everything lives in this scope (main thread):
 * the screen cancels it when it closes.
 */
internal fun CoroutineScope.watchRunOptions(
    presenter: RunOptionsPresenter,
    onModel: (ReportSheetRunOptions) -> Unit,
) {
    launch { presenter.model.collect { onModel(it) } }
    val plugin = runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()
    val flow = plugin?.let { p -> FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, this) }
    if (flow != null) launch { flow.verifyAvailability.collect(presenter::onAvailability) }
    val connection = runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    launch {
        connection.map { it is SnapbugConnectionState.Connected }.distinctUntilChanged().collect { connected ->
            if (!connected) {
                // An answer from a desktop we are no longer connected to says nothing: back to the default.
                presenter.onAvailability(null)
                return@collect
            }
            val appId = currentAppInfo()?.packageName
            if (flow != null && appId != null) flow.checkVerify(appId, "ios")
        }
    }
}
