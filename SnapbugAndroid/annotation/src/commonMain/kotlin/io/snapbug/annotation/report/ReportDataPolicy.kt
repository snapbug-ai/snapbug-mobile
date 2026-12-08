package io.snapbug.annotation.report

import kotlinx.serialization.Serializable

/** Категории данных, которые опционально прикладываются к багрепорту. */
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
 * Политика «какие категории прикладывать к отчёту».
 * [enabled] хранит только явно заданные значения; отсутствующие берутся из [DEFAULT_REPORT_DATA_POLICY].
 */
@Serializable
data class ReportDataPolicy(
    val version: Int = 1,
    val enabled: Map<ReportDataCategory, Boolean> = emptyMap(),
)

/** Дефолты фичи: скриншот/аналитика/крэш — включены; логи/тела сети/prefs — выключены. */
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

/** Значение категории с учётом дефолтов. */
fun ReportDataPolicy.isEnabled(category: ReportDataCategory): Boolean =
    enabled[category] ?: DEFAULT_REPORT_DATA_POLICY.enabled.getValue(category)
