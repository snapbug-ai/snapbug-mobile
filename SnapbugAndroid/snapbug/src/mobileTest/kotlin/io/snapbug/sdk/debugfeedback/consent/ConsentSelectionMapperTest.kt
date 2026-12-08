package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.DEFAULT_REPORT_DATA_POLICY
import io.snapbug.annotation.report.ReportDataCategory
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsentSelectionMapperTest {
    @Test
    fun seedProducesCheckedMapForAllSix() {
        val checks = ConsentSelectionMapper.toChecks(DEFAULT_REPORT_DATA_POLICY)
        assertEquals(6, checks.size)
        assertEquals(true, checks.getValue(ReportDataCategory.SCREENSHOT))
        assertEquals(false, checks.getValue(ReportDataCategory.LOGS))
    }

    @Test
    fun checksProduceConsentCategoriesAndOverride() {
        val checks = mapOf(
            ReportDataCategory.SCREENSHOT to true, ReportDataCategory.ANALYTICS to false,
            ReportDataCategory.CRASH to true, ReportDataCategory.LOGS to true,
            ReportDataCategory.NETWORK_BODIES to false, ReportDataCategory.SHARED_PREFS to false,
        )
        val result = ConsentSelectionMapper.fromChecks(checks)
        assertEquals(listOf("SCREENSHOT", "CRASH", "LOGS"), result.consentCategories)
        assertEquals(checks.mapKeys { it.key }, result.override.enabled)
    }
}
