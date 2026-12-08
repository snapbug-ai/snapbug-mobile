package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenshotRetentionPolicyTest {
    @Test
    fun screenshotDeclinedIsNotConsented() {
        val categories = listOf(ReportDataCategory.LOGS.name, ReportDataCategory.CRASH.name)
        assertFalse(ScreenshotRetentionPolicy.isScreenshotConsented(categories))
    }

    @Test
    fun screenshotAllowedIsConsented() {
        val categories = listOf(ReportDataCategory.SCREENSHOT.name, ReportDataCategory.LOGS.name)
        assertTrue(ScreenshotRetentionPolicy.isScreenshotConsented(categories))
    }

    @Test
    fun emptyConsentCategoriesIsNotConsented() {
        assertFalse(ScreenshotRetentionPolicy.isScreenshotConsented(emptyList()))
    }
}
