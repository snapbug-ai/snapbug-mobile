package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.sdk.SnapbugLogger

/** An extra report file: [remotePath] is the name inside the package (`extra/...`), [localPath] the file on the device. */
internal data class CollectedFile(val remotePath: String, val localPath: String)

/** Produces one optional extra report file for a given [ReportFileCollector] category. */
internal fun interface ReportFileProducer {
    /** Returns the file to send, or null if there's nothing. May throw — the caller swallows it. */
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
