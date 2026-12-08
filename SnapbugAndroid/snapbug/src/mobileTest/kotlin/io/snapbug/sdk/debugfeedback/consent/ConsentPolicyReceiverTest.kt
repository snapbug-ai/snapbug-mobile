package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.isEnabled
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsentPolicyReceiverTest {
    private class FakeStore : ConsentStore {
        var central: String? = null
        var override: String? = null
        override fun loadCentralPolicyJson() = central
        override fun saveCentralPolicyJson(json: String) { central = json }
        override fun loadOverrideJson() = override
        override fun saveOverrideJson(json: String) { override = json }
    }

    @Test
    fun policyJsonIsCachedAsCentral() {
        val store = FakeStore()
        ConsentPolicyReceiver.onPolicyJson("""{"version":1,"enabled":{"LOGS":true}}""", store)
        assertTrue(ReportPolicyResolver.resolveSeed(store).isEnabled(ReportDataCategory.LOGS))
    }

    @Test
    fun malformedPolicyJsonIsIgnored() {
        val store = FakeStore()
        ConsentPolicyReceiver.onPolicyJson("not json", store) // must not throw
        assertNull(store.central)
    }
}
