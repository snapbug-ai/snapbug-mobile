package io.snapbug.annotation.report

import kotlinx.serialization.Serializable

/** Data categories that can optionally be attached to a bug report. */
@Serializable
enum class ReportDataCategory {
    SCREENSHOT,
    ANALYTICS,
    CRASH,
    LOGS,
    NETWORK_BODIES,
    SHARED_PREFS,
}

/**
 * Which categories to attach to a report. [enabled] holds only explicitly set values; missing
 * ones come from [DEFAULT_REPORT_DATA_POLICY].
 */
@Serializable
data class ReportDataPolicy(
    val version: Int = 1,
    val enabled: Map<ReportDataCategory, Boolean> = emptyMap(),
)

/** Defaults: screenshot/analytics/crash on; logs/network bodies/prefs off. */
val DEFAULT_REPORT_DATA_POLICY: ReportDataPolicy = ReportDataPolicy(
    version = 1,
    enabled = mapOf(
        ReportDataCategory.SCREENSHOT to true,
        ReportDataCategory.ANALYTICS to true,
        ReportDataCategory.CRASH to true,
        ReportDataCategory.LOGS to false,
        ReportDataCategory.NETWORK_BODIES to false,
        ReportDataCategory.SHARED_PREFS to false,
    ),
)

/** The category's value, falling back to the defaults. */
fun ReportDataPolicy.isEnabled(category: ReportDataCategory): Boolean =
    enabled[category] ?: DEFAULT_REPORT_DATA_POLICY.enabled.getValue(category)
