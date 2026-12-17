package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.flow.FlowParse.str
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A "Fix" run on the device's own report waits for a human: [gate] is `gate0` questions, `gate1`
 * plan, `gate2` acceptance, or `limit`. [question] is the planner's first question (`gate0`), shown
 * right in the notification.
 */
internal data class DecisionNeeded(
    val taskId: String,
    val gate: String,
    val message: String?,
    val title: String?,
    val question: String? = null,
)

/**
 * "Your decision is needed" from the `runUpdate` push. Only for this device's reports
 * ([ownReportTitle] ≠ `null`: the report is in local storage) and once per wait: the desktop
 * re-sends waiting runs on every connect.
 */
internal class FlowDecisionWatcher(private val ownReportTitle: (taskId: String) -> String?) {
    private val announced = HashMap<String, String>()

    /** Own runs currently waiting for a decision; badge counts are based on them. */
    val waiting: Set<String> get() = announced.keys.toSet()

    fun onEvent(event: FlowEvent): DecisionNeeded? {
        if (event.method != Protocol.ToDevice.DebugFeedback.Method.RunUpdate) return null
        val body = runCatching { Json.parseToJsonElement(event.body).jsonObject }.getOrNull() ?: return null
        val taskId = body.str("taskId") ?: return null
        val waiting = body["waiting"] as? JsonObject
        val gate = waiting?.str("gate")
        if (gate == null) {
            announced.remove(taskId)
            return null
        }
        val title = ownReportTitle(taskId) ?: return null
        if (announced.put(taskId, gate) == gate) return null
        val question = FlowParse.waiting(waiting)?.questions?.firstOrNull()?.q
        return DecisionNeeded(taskId, gate, waiting.str("message"), title.takeIf { it.isNotBlank() }, question)
    }
}

/**
 * Process-wide watcher: pushes from the current `Snapbug.instance` → [needed]. Platform screens
 * show a notification that leads to the task card, where the decision is made (`runAnswer`/`runGate`).
 */
@OptIn(ExperimentalAtomicApi::class, ExperimentalCoroutinesApi::class)
internal object FlowDecisions {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> SnapbugLogger.logError("FlowDecisions", e) },
    )
    private val _needed = MutableSharedFlow<DecisionNeeded>(extraBufferCapacity = 8)
    val needed: SharedFlow<DecisionNeeded> = _needed.asSharedFlow()
    private val _pending = MutableStateFlow<Set<String>>(emptySet())

    /** IDs of own tasks whose runs await a decision; the size is the badge number. */
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        val watcher = FlowDecisionWatcher { taskId ->
            ReportsRuntime.engineState.value?.listing?.value?.reports
                ?.firstOrNull { it.reportId == taskId }
                ?.let { it.manifest?.description.orEmpty() }
        }
        scope.launch {
            ReportsRuntime.connected
                .flatMapLatest { up ->
                    if (!up) emptyFlow() else Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class)?.flowEvents ?: emptyFlow()
                }
                .collect { event ->
                    watcher.onEvent(event)?.let(_needed::tryEmit)
                    _pending.value = watcher.waiting
                }
        }
    }
}
