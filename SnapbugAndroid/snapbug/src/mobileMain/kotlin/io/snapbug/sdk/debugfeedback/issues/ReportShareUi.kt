package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.StoredReport

/** What can be handed out of a report via the system "Share". */
internal enum class ReportShareAction {
    /** The whole package as an `sb_*.zip` file ([sharedPackageFileName]); the desktop imports it by drag and drop. */
    PACKAGE,

    /** The first screenshot image ([shareableScreenshotPath]). */
    SCREENSHOT,
}

/**
 * "Share" actions available for a report, in menu order.
 * Package: any undamaged report, including one being sent — a copy goes out, the queue doesn't see
 * it. A damaged ([isDamaged]) package isn't shared: the desktop wouldn't accept it anyway.
 * Screenshot: only if there's something to show without revealing hidden content
 * ([shareableScreenshotPath] not `null`).
 */
internal fun shareActions(report: StoredReport): List<ReportShareAction> = buildList {
    if (!report.isDamaged) add(ReportShareAction.PACKAGE)
    if (shareableScreenshotPath(report) != null) add(ReportShareAction.SCREENSHOT)
}

/**
 * Package file name for "Share": `sb_<time>-<tail>.zip`. It's the same package stored as
 * `<reportId>.snapbug`; the desktop accepts both extensions and recognizes a report by
 * `manifest.json`, not by name. `.zip` lets a recipient without Snapbug open it with an archiver.
 */
internal fun sharedPackageFileName(reportId: String): String = "${sharedFileStem(reportId)}.zip"

internal fun sharedScreenshotFileName(reportId: String): String = "${sharedFileStem(reportId)}.jpg"

/** `fb-1790524816264-af568c` → `sb_1790524816264-af568c`: a Snapbug prefix instead of the internal `fb-`. */
private fun sharedFileStem(reportId: String): String = "sb_" + reportId.removePrefix("fb-")

internal const val SHARED_PACKAGE_MIME_TYPE = "application/zip"

/**
 * Human-readable consent category from the manifest (`consentCategories`, a [ReportDataCategory] name).
 * An unknown name (a category newer than this SDK) is shown as is: in a privacy warning a raw name
 * beats silence.
 */
internal fun consentCategoryLabel(name: String): String =
    when (ReportDataCategory.entries.firstOrNull { it.name == name }) {
        ReportDataCategory.SCREENSHOT -> Strings.categoryScreenshot
        ReportDataCategory.ANALYTICS -> Strings.categoryAnalytics
        ReportDataCategory.CRASH -> Strings.categoryCrash
        ReportDataCategory.LOGS -> Strings.categoryLogs
        ReportDataCategory.NETWORK_BODIES -> Strings.categoryNetwork
        ReportDataCategory.SHARED_PREFS -> Strings.categoryPrefs
        null -> name
    }

/**
 * Confirmation text before handing the package out. The package carries the original screenshots
 * and data consented for the desktop, so the user must see exactly what leaves. Screenshots are
 * named at the start, so `SCREENSHOT` isn't repeated in the data list. With blur ([hasBlur]) there's
 * an extra line: only the rendered copy is blurred, the original screenshot is in the package as is.
 */
internal fun packageShareWarning(report: StoredReport): String {
    val categories = report.manifest?.consentCategories.orEmpty()
        .filter { it != ReportDataCategory.SCREENSHOT.name }
        .distinct()
        .map(::consentCategoryLabel)
        .takeIf { it.isNotEmpty() }
        ?.joinToString(", ")
    val warning = Strings.issuesShareReportWarning(categories)
    return if (hasBlur(report)) warning + "\n\n" + Strings.issuesShareReportBlurWarning else warning
}
