package io.snapbug.sdk.debugfeedback.consent

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportFileCollectorTest {
    @Test fun collectsOnlyConsentedAndToleratesFailures() = runTest {
        val producers = mapOf(
            "ANALYTICS" to ReportFileProducer { CollectedFile("analytics.json", "/tmp/a.json") },
            "LOGS" to ReportFileProducer { throw RuntimeException("boom") },   // failure → skipped
            "NETWORK_BODIES" to ReportFileProducer { null },                  // nothing → skipped
        )
        val out = ReportFileCollector.collect(
            taskId = "t1",
            consentCategories = listOf("ANALYTICS", "LOGS"),   // NETWORK not consented
            producers = producers,
        )
        assertEquals(listOf(CollectedFile("analytics.json", "/tmp/a.json")), out)
    }
}
