package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.DEFAULT_REPORT_DATA_POLICY
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.ReportDataPolicy
import kotlinx.serialization.json.Json

internal object ReportPolicyResolver {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Priority: the user's local override → central policy → hardcoded defaults. */
    fun resolveSeed(store: ConsentStore): ReportDataPolicy =
        parse(store.loadOverrideJson())
            ?: parse(store.loadCentralPolicyJson())
            ?: DEFAULT_REPORT_DATA_POLICY

    fun saveOverride(store: ConsentStore, policy: ReportDataPolicy) =
        store.saveOverrideJson(json.encodeToString(ReportDataPolicy.serializer(), policy))

    /**
     * Writes the user's choice ONLY if it differs from the seed they were shown.
     *
     * The override beats the central policy, so writing it on every send would freeze the category
     * set at the first report: an organization tightening its policy later could no longer affect
     * any device that had sent something, even though the user never toggled anything.
     *
     * Returns `true` if the override was written.
     */
    fun saveOverrideIfChanged(
        store: ConsentStore,
        seedChecks: Map<ReportDataCategory, Boolean>,
        currentChecks: Map<ReportDataCategory, Boolean>,
    ): Boolean {
        if (currentChecks == seedChecks) return false
        saveOverride(store, ConsentSelectionMapper.fromChecks(currentChecks).override)
        return true
    }

    fun saveCentral(store: ConsentStore, policy: ReportDataPolicy) =
        store.saveCentralPolicyJson(json.encodeToString(ReportDataPolicy.serializer(), policy))

    private fun parse(s: String?): ReportDataPolicy? =
        s?.let { runCatching { json.decodeFromString(ReportDataPolicy.serializer(), it) }.getOrNull() }
}
