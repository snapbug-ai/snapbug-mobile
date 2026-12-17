package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.internal.logWarning
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private const val TAG = "SnapbugDebugFeedback"

/**
 * Bridges [SnapbugDebugFeedbackPlugin.policyUpdates] (raw `ToDevice.policy`
 * bodies) into [ConsentPolicyReceiver], which owns policy decode + cache.
 *
 * [attach] is idempotent and best-effort: call it once from each platform's
 * SDK init entry point (after plugin install), e.g.
 * [io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk.init] on Android.
 */
internal object ConsentPolicyBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var attached = false

    fun attach() {
        if (attached) return
        attached = true
        scope.launch {
            try {
                val plugin = Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class)
                if (plugin == null) {
                    logWarning(TAG, "ConsentPolicyBridge: Snapbug.instance was null at attach time — policy updates will not be received this session")
                    return@launch
                }
                forward(plugin.policyUpdates)
            } catch (t: Throwable) {
                logWarning(TAG, "ConsentPolicyBridge: failed to attach — ${t::class.simpleName}: ${t.message}")
            }
        }
    }

    /**
     * Collects [policyUpdates] and forwards each emission to
     * [ConsentPolicyReceiver.onPolicyJson], isolating per-emission failures so
     * one bad update doesn't kill the collector.
     *
     * Separate from [attach] so it can be tested with a fake [Flow] and
     * [ConsentStore], without a real [Snapbug] instance.
     */
    internal suspend fun forward(
        policyUpdates: Flow<String>,
        store: ConsentStore = createConsentStore(),
    ) {
        policyUpdates.collect { policyJson ->
            // An uncaught exception here would exit collect and silently drop
            // every later policy update for the process lifetime.
            try {
                ConsentPolicyReceiver.onPolicyJson(policyJson, store)
            } catch (t: Throwable) {
                logError(TAG, "ConsentPolicyBridge: failed to apply policy update", t)
            }
        }
    }
}
