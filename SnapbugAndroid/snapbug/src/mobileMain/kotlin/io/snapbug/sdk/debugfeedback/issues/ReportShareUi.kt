package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.StoredReport

/** Что можно отдать наружу из отчёта через системное «Поделиться». */
internal enum class ReportShareAction {
    /** Пакет целиком, файлом `sb_*.zip` ([sharedPackageFileName]) — десктоп импортирует его перетаскиванием в окно. */
    PACKAGE,

    /** Картинка первого скриншота ([shareableScreenshotPath]). */
    SCREENSHOT,
}

/**
 * Доступные действия «Поделиться» для отчёта, в порядке показа в меню.
 * Пакет — любому неповреждённому отчёту, в том числе тому, что сейчас отправляется: наружу уходит
 * копия, очередь её не видит. Повреждённый ([isDamaged]) пакет наружу не отдаётся: десктоп его всё
 * равно не примет. Скриншот — только если есть что показать без раскрытия скрытого
 * ([shareableScreenshotPath] не `null`).
 */
internal fun shareActions(report: StoredReport): List<ReportShareAction> = buildList {
    if (!report.isDamaged) add(ReportShareAction.PACKAGE)
    if (shareableScreenshotPath(report) != null) add(ReportShareAction.SCREENSHOT)
}

/**
 * Имя файла пакета в «Поделиться»: `sb_<время>-<хвост>.zip`. Внутри это тот же пакет, что лежит в
 * хранилище как `<reportId>.snapbug`; десктоп принимает оба расширения и узнаёт отчёт по
 * `manifest.json`, а не по имени. `.zip` — чтобы получатель без Snapbug открыл файл архиватором.
 */
internal fun sharedPackageFileName(reportId: String): String = "${sharedFileStem(reportId)}.zip"

/** Имя JPEG в «Поделиться скриншотом» — с той же основой, что у пакета. */
internal fun sharedScreenshotFileName(reportId: String): String = "${sharedFileStem(reportId)}.jpg"

/** `fb-1790524816264-af568c` → `sb_1790524816264-af568c`: префикс Snapbug вместо внутреннего `fb-`. */
private fun sharedFileStem(reportId: String): String = "sb_" + reportId.removePrefix("fb-")

/** MIME пакета в «Поделиться»: это обычный zip. */
internal const val SHARED_PACKAGE_MIME_TYPE = "application/zip"

/**
 * Категория согласия из манифеста (`consentCategories`, имя [ReportDataCategory]) по-человечески.
 * Незнакомое имя (категория новее этой версии SDK) показывается как есть: в предупреждении
 * о приватности лучше сырое имя, чем молчание.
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
 * Текст подтверждения перед отдачей пакета наружу. Пакет несёт исходные скриншоты и данные,
 * согласие на которые давалось для десктопа, — пользователь должен видеть, что именно уйдёт.
 * Скриншоты уже названы в начале текста, поэтому категория `SCREENSHOT` в перечень данных не
 * попадает. Если в отчёте есть размытие ([hasBlur]) — отдельная строка: размыта только
 * отрисованная копия, исходный скриншот в пакете лежит как был.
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
