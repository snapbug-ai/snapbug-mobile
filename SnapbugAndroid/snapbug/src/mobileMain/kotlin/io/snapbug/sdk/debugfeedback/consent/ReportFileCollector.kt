package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.sdk.SnapbugLogger

/** Один дополнительный файл отчёта: [remotePath] — имя внутри пакета (`extra/...`), [localPath] — файл на устройстве. */
internal data class CollectedFile(val remotePath: String, val localPath: String)

/** Produces one optional extra report file for a given [ReportFileCollector] category. */
internal fun interface ReportFileProducer {
    /** Возвращает файл для отправки или null, если слать нечего. Может бросить — вызывающий глотает. */
    suspend fun produce(taskId: String): CollectedFile?
}

/**
 * Aggregates extra report files gated by consent: only producers whose category key is present
 * in [consentCategories] are invoked, and any producer failure/null result is skipped
 * (best-effort — never aborts the report).
 */
internal object ReportFileCollector {
    suspend fun collect(
        taskId: String,
        consentCategories: List<String>,
        producers: Map<String, ReportFileProducer>,
    ): List<CollectedFile> = buildList {
        for ((category, producer) in producers) {
            if (category !in consentCategories) continue
            val file = runCatching { producer.produce(taskId) }
                .onFailure { SnapbugLogger.logError("report-file collect failed: $category", it) }
                .getOrNull() ?: continue
            add(file)
        }
    }
}
