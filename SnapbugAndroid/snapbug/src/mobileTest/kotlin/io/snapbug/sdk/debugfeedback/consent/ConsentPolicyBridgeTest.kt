package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.isEnabled
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Tests [ConsentPolicyBridge.forward] — the glue between the plugin's
 * `policyUpdates` flow and [ConsentPolicyReceiver]. [ConsentPolicyBridge.attach]
 * itself is not covered here: it resolves a live [io.snapbug.sdk.Snapbug.instance]
 * and plugin instance, which would require heavy SDK-init infra to fake. [forward]
 * is the actual behavior worth verifying (an emission ends up cached) and is
 * exercised directly against a fake source flow + [ConsentStore], with no
 * Snapbug dependency at all.
 */
class ConsentPolicyBridgeTest {
    private class FakeStore : ConsentStore {
        var central: String? = null
        var override: String? = null
        override fun loadCentralPolicyJson() = central
        override fun saveCentralPolicyJson(json: String) { central = json }
        override fun loadOverrideJson() = override
        override fun saveOverrideJson(json: String) { override = json }
    }

    @Test
    fun emittedPolicyJsonEndsUpCached() = runTest {
        val store = FakeStore()
        val source = flowOf("""{"version":1,"enabled":{"LOGS":true}}""")

        ConsentPolicyBridge.forward(source, store)

        assertTrue(ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.LOGS))
    }

    @Test
    fun malformedEmissionIsIsolatedAndLaterValidEmissionStillCaches() = runTest {
        val store = FakeStore()
        val source = flowOf(
            "not json",
            """{"version":1,"enabled":{"CRASH":true}}""",
        )

        ConsentPolicyBridge.forward(source, store) // must not throw

        assertTrue(ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.CRASH))
    }
}
