package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.annotation.AnnotationDataType
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport

/** Report badge kind; the platform picks the color by kind. */
internal enum class ReportBadgeKind { SENT, SENDING, ON_DEVICE, NOT_SENT, CORRUPT }

/**
 * Report badge: [label] is the short badge text, [detail] an explanation on a separate line
 * (localized reason for a failed send, without repeating "not sent"); `null` means no explanation.
 */
internal class ReportBadge(val kind: ReportBadgeKind, val label: String, val detail: String? = null)

/**
 * Whether the report is damaged: the package is unreadable ([StoredReport.isCorrupt]) or was marked
 * broken when the store opened ([io.snapbug.reportcore.ReportState.corrupt]). The queue never sends
 * such a report, so it gets no send button.
 */
internal val StoredReport.isDamaged: Boolean get() = isCorrupt || state.corrupt

/**
 * Badge by send state. Damage beats status: a damaged `pending` will never go out, and "on device"
 * would promise a send that won't happen.
 */
internal fun reportBadge(report: StoredReport): ReportBadge {
    if (report.isDamaged) return ReportBadge(ReportBadgeKind.CORRUPT, Strings.issuesCorrupt)
    return when (report.state.status) {
        ReportStatus.SENT -> ReportBadge(ReportBadgeKind.SENT, Strings.issuesSent)
        ReportStatus.SENDING -> ReportBadge(ReportBadgeKind.SENDING, Strings.issuesSending)
        ReportStatus.PENDING -> {
            val error = report.state.lastError?.takeIf { it.isNotBlank() }
            if (error == null) {
                ReportBadge(ReportBadgeKind.ON_DEVICE, Strings.issuesOnDevice)
            } else {
                ReportBadge(ReportBadgeKind.NOT_SENT, Strings.issuesNotSent, sendFailureText(sendFailureOf(error)))
            }
        }
    }
}

/** Reason for a failed send, in a form that can be shown to the user. */
internal enum class SendFailure { TOO_LARGE, DISK_FULL, DESKTOP_OUTDATED, REJECTED, DESKTOP_ERROR, TRANSFER }

/**
 * Desktop refusal code → user-facing reason. The queue writes the refusal reason to `lastError` as
 * is: for [io.snapbug.reportcore.DeliveryOutcome.Rejected] it's the `packageReject.reason` code
 * (`too_large`, `disk_full`, `id_conflict`, …), for a transient failure the transport or exception
 * text ("channel stalled", "transport changed", timeouts). Refusal codes are the ones the desktop
 * sends, including invalid-package reasons in lowercase; a corrupted entry inside the package is
 * `entry_checksum_mismatch`, while `checksum_mismatch` is a retryable transfer corruption. Anything
 * unknown is [SendFailure.TRANSFER]: the raw text is never shown, it stays in `state.json`.
 */
internal fun sendFailureOf(lastError: String): SendFailure = when (lastError.trim().lowercase()) {
    "too_large" -> SendFailure.TOO_LARGE
    "disk_full" -> SendFailure.DISK_FULL
    // The desktop doesn't know the package `formatVersion`: "update the desktop".
    "unsupported_version" -> SendFailure.DESKTOP_OUTDATED
    "id_conflict", "report_id_mismatch", "bad_report_id", "bad_offer", "bad_path",
    "corrupt_structure", "unsupported_entry", "bad_order", "bad_manifest",
    "manifest_mismatch", "entry_checksum_mismatch",
    -> SendFailure.REJECTED
    "io_error", "internal_error" -> SendFailure.DESKTOP_ERROR
    else -> SendFailure.TRANSFER
}

internal fun sendFailureText(failure: SendFailure): String = when (failure) {
    SendFailure.TOO_LARGE -> Strings.issuesFailureTooLarge
    SendFailure.DISK_FULL -> Strings.issuesFailureDiskFull
    SendFailure.DESKTOP_OUTDATED -> Strings.issuesFailureDesktopOutdated
    SendFailure.REJECTED -> Strings.issuesFailureRejected
    SendFailure.DESKTOP_ERROR -> Strings.issuesFailureDesktopError
    SendFailure.TRANSFER -> Strings.issuesFailureTransfer
}

/**
 * Whether a send can be started from this report: only an undamaged `pending`, including one the
 * desktop rejected ([io.snapbug.reportcore.ReportState.rejected]) — it won't go out by itself, and
 * the button is the only way to retry. The caller checks the connection; without it "Send again"
 * does nothing.
 */
internal fun canResend(report: StoredReport): Boolean =
    !report.isDamaged && report.state.status == ReportStatus.PENDING

/** Only a report being sent right now can't be deleted. */
internal fun canDelete(report: StoredReport): Boolean = report.state.status != ReportStatus.SENDING

/** A video report has a video recording in the package; otherwise it counts as a screenshot report. */
internal fun isVideoReport(report: StoredReport): Boolean =
    report.manifest?.files?.any { it.path == PackagePaths.VIDEO } == true

internal fun hasFirstScreenshot(report: StoredReport): Boolean =
    report.manifest?.files?.any { it.path == PackagePaths.screenshot(0) } == true

/**
 * Whether the report's screenshots have blur. The original of such a report must not be shared: the
 * user hid part of the screen, and it's blurred only on the rendered copy
 * (`PackagePaths.annotatedScreenshot`). No copy — nothing to share. An unreadable manifest counts as
 * blurred: what it hides is unknown.
 */
internal fun hasBlur(report: StoredReport): Boolean {
    val manifest = report.manifest ?: return true
    // Compared the same way as the reverse parse in `ReportDraftFactory.pixelAnnotationsOf`: the name is written in lowercase.
    return manifest.annotations.any { it.type.equals(AnnotationDataType.BLUR.name, ignoreCase = true) }
}

/**
 * Which package entry to share, or `null` if there's nothing to share (no button).
 * The rendered copy of the first screenshot wins: it has the hidden parts blurred. Without it, the
 * original, but only if the report has no blur ([hasBlur]); otherwise what the user covered would
 * leak.
 */
internal fun shareableScreenshotPath(report: StoredReport): String? {
    val files = report.manifest?.files ?: return null
    val annotated = PackagePaths.annotatedScreenshot(0)
    if (files.any { it.path == annotated }) return annotated
    val original = PackagePaths.screenshot(0)
    if (files.none { it.path == original } || hasBlur(report)) return null
    return original
}
