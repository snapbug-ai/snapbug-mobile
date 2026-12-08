package io.snapbug.sdk.debugfeedback.consent

/**
 * Shared consent resolution + file collection for BOTH iOS send flows, so the
 * screenshot flow and the video flow never drift. The screenshot flow overrides
 * the resolved categories with the user's interactive toggles (Plan 4 Task 5);
 * the video flow uses the resolved seed silently.
 */
internal object IosConsent {
    /** Central policy + local override → enabled category wire-names (default policy fallback). */
    fun resolveCategories(): List<String> {
        val seed = ReportPolicyResolver.resolveSeed(createConsentStore())
        return ConsentSelectionMapper.fromChecks(ConsentSelectionMapper.toChecks(seed)).consentCategories
    }

    /** Gather extra report files for [categories]. Best-effort (never throws). */
    suspend fun collect(taskId: String, categories: List<String>): List<CollectedFile> =
        ReportFileCollector.collect(taskId, categories, reportFileProducers())
}
