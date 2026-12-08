package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory

/**
 * Pure (UI-free, testable) gate for whether a captured screenshot may be
 * retained or sent, given the resolved consent categories returned by
 * [ConsentSelectionMapper.fromChecks].
 *
 * Declining SCREENSHOT in the consent dialog must be honored everywhere the
 * screenshot could otherwise resurface — not just at send time (empty
 * `screenshotPaths`), but also at local-persistence time. If a declined
 * screenshot is written into the on-device Issues store anyway, the
 * `IssuesScreen` resend button (which has no consent gate of its own) can
 * later ship exactly the data the user opted out of. Both send paths
 * (`DebugFeedbackOverlayImpl`, `overlay/AnnotationActivity`) must use this
 * single check for both decisions so they can't drift apart.
 */
internal object ScreenshotRetentionPolicy {
    fun isScreenshotConsented(consentCategories: List<String>): Boolean =
        ReportDataCategory.SCREENSHOT.name in consentCategories
}
