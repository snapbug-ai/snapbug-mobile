package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory

/**
 * Чистая (без UI, тестируемая) проверка: можно ли снять живой дамп потоков и положить его
 * в пакет отчёта записью `stacktrace` (см. `ReportDraftFactory`), при согласиях, которые
 * вернул [ConsentSelectionMapper.fromChecks].
 *
 * Пара к [ScreenshotRetentionPolicy]: одна проверка в момент сборки, чтобы отклонённая
 * категория CRASH не вернула дамп потоков в отчёт.
 *
 * Гейтится только живой дамп. Хранение записи о падении (`last_crash.json`) сюда не входит —
 * см. бриф задачи 8 плана 3.
 */
internal object CrashConsentPolicy {
    fun isCrashConsented(consentCategories: List<String>): Boolean =
        ReportDataCategory.CRASH.name in consentCategories
}
