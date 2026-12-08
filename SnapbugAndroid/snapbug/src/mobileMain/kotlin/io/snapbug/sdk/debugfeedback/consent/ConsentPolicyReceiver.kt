package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataPolicy
import kotlinx.serialization.json.Json

/**
 * Decodes a `ToDevice.debugFeedback.policy` body and caches it as the device's
 * central [ReportDataPolicy] (see [ReportPolicyResolver.saveCentral]). Lives in
 * debug-feedback (`mobileMain`) — the plugin that receives the raw message lives in
 * `:snapbug`, which cannot depend on this module (reverse dependency direction),
 * so the plugin forwards the raw JSON here via [io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin.policyUpdates].
 */
internal object ConsentPolicyReceiver {
    private val json = Json { ignoreUnknownKeys = true }

    /** Decodes a ToDevice.policy body and caches it as the central policy. Ignores malformed input. */
    fun onPolicyJson(policyJson: String, store: ConsentStore = createConsentStore()) {
        val policy = runCatching { json.decodeFromString(ReportDataPolicy.serializer(), policyJson) }.getOrNull()
            ?: return
        ReportPolicyResolver.saveCentral(store, policy)
    }
}
