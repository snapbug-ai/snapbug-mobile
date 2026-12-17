package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.DEFAULT_REPORT_DATA_POLICY
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.ReportDataPolicy
import io.snapbug.annotation.report.isEnabled
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReportPolicyResolverTest {

    private class FakeStore : ConsentStore {
        var central: String? = null
        var override: String? = null
        override fun loadCentralPolicyJson() = central
        override fun saveCentralPolicyJson(json: String) { central = json }
        override fun loadOverrideJson() = override
        override fun saveOverrideJson(json: String) { override = json }
    }

    @Test
    fun seedFallsBackToHardcodedDefaultsWhenEmpty() {
        val seed = ReportPolicyResolver.resolveSeed(FakeStore())
        assertEquals(DEFAULT_REPORT_DATA_POLICY.enabled, seed.enabled)
    }

    @Test
    fun centralUsedWhenNoOverride() {
        val store = FakeStore()
        ReportPolicyResolver.saveCentral(store, ReportDataPolicy(enabled = mapOf(ReportDataCategory.LOGS to true)))
        assertTrue(ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.LOGS))
    }

    @Test
    fun overrideWinsOverCentral() {
        val store = FakeStore()
        ReportPolicyResolver.saveCentral(store, ReportDataPolicy(enabled = mapOf(ReportDataCategory.LOGS to true)))
        ReportPolicyResolver.saveOverride(store, ReportDataPolicy(enabled = mapOf(ReportDataCategory.LOGS to false)))
        assertEquals(false, ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.LOGS))
    }

    /**
     * Sending without touching a single toggle is not a choice, and it must not be recorded as
     * one. Because the override outranks the central policy, writing it unconditionally would
     * freeze the category set on the very first report: an organisation tightening its policy
     * later could no longer reach any device that had ever sent something.
     */
    @Test
    fun anUntouchedDialogDoesNotWriteAnOverride() {
        val store = FakeStore()
        ReportPolicyResolver.saveCentral(store, ReportDataPolicy(enabled = mapOf(ReportDataCategory.LOGS to true)))
        val seed = ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(store))

        val wrote = ReportPolicyResolver.saveOverrideIfChanged(store, seed, seed)

        assertEquals(false, wrote)
        assertEquals(null, store.override)
    }

    @Test
    fun aChangedToggleIsPersisted() {
        val store = FakeStore()
        ReportPolicyResolver.saveCentral(store, ReportDataPolicy(enabled = mapOf(ReportDataCategory.LOGS to true)))
        val seed = ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(store))

        val wrote = ReportPolicyResolver.saveOverrideIfChanged(
            store = store,
            seedChecks = seed,
            currentChecks = seed + (ReportDataCategory.LOGS to false),
        )

        assertTrue(wrote)
        assertEquals(false, ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.LOGS))
    }

    /**
     * The stored override keeps outranking a policy the organisation changes afterwards — that
     * is the whole point of an override, and exactly why it must only be written on purpose.
     */
    @Test
    fun aStoredOverrideStillSurvivesALaterCentralPolicy() {
        val store = FakeStore()
        val seed = ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(store))
        // ANALYTICS is on by default, so switching it off is a real change (LOGS is already off).
        val wrote = ReportPolicyResolver.saveOverrideIfChanged(
            store = store,
            seedChecks = seed,
            currentChecks = seed + (ReportDataCategory.ANALYTICS to false),
        )
        assertTrue(wrote)

        ReportPolicyResolver.saveCentral(
            store,
            ReportDataPolicy(enabled = mapOf(ReportDataCategory.ANALYTICS to true)),
        )

        assertEquals(false, ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.ANALYTICS))
    }
}
