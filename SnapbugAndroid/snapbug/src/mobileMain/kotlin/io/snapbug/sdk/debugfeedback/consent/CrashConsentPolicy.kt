package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory

/**
 * Pure (UI-free, testable) check: may a live thread dump be taken and put into the report package
 * as a `stacktrace` entry (see `ReportDraftFactory`), given the consents returned by
 * [ConsentSelectionMapper.fromChecks].
 *
 * Counterpart of [ScreenshotRetentionPolicy]: a single check at build time, so a declined CRASH
 * category can't bring the thread dump back into the report.
 *
 * Only the live dump is gated; storing the crash record (`last_crash.json`) is out of scope here.
 */
internal object CrashConsentPolicy {
    fun isCrashConsented(consentCategories: List<String>): Boolean =
        ReportDataCategory.CRASH.name in consentCategories
}
