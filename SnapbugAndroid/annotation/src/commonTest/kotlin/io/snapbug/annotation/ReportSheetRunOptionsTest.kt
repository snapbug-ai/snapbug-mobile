package io.snapbug.annotation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportSheetRunOptionsTest {
    private fun options(verifyDisabled: String? = null) = ReportSheetRunOptions(
        title = "More options",
        summary = listOf(ReportSheetSummaryPart("With a plan", false), ReportSheetSummaryPart("auto-approve", true)),
        howLabel = "How to fix",
        howOptions = listOf(ReportSheetChoice("With a plan", true) {}, ReportSheetChoice("Quick fix", false) {}),
        autoApproveLabel = "Auto-approve plan",
        autoApproveHint = "hint",
        autoApprove = true,
        onAutoApprove = {},
        verifyLabel = "Verification",
        verifyOptions = if (verifyDisabled == null) listOf(ReportSheetChoice("On a device", true) {}) else emptyList(),
        verifyDisabledText = verifyDisabled,
    )

    @Test
    fun summaryAndSelectedLabels() {
        assertEquals("With a plan · auto-approve", options().summaryText())
        assertEquals("With a plan", options().selectedHowLabel())
        assertEquals("On a device", options().selectedVerifyLabel())
        assertNull(options("unavailable · no device").selectedVerifyLabel())
    }
}
