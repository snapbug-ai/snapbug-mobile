package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.collect.collectPrefsJson
import io.snapbug.sdk.network.core.networkPlugin
import io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin
import io.snapbug.sdk.plugins.debugfeedback.DebugFeedbackFiles
import io.snapbug.sdk.plugins.logs.SnapbugLogsPlugin
import java.io.File

/**
 * Single shared source of extra-report-file producers, used identically by BOTH
 * Android send paths ([io.snapbug.sdk.debugfeedback.internal.DebugFeedbackOverlayImpl]
 * and [io.snapbug.sdk.debugfeedback.overlay.AnnotationActivity]) so they can never drift.
 *
 * Tasks 4-8 populate this map with one [ReportFileProducer] per consent
 * category (analytics, logs, network, prefs). Currently: SHARED_PREFS (Task 4),
 * ANALYTICS (Task 5), NETWORK_BODIES (Task 6), LOGS (Task 7).
 */
internal fun reportFileProducers(): Map<String, ReportFileProducer> = mapOf(
    "SHARED_PREFS" to ReportFileProducer { taskId ->
        val json = collectPrefsJson() ?: return@ReportFileProducer null
        if (json.isBlank()) return@ReportFileProducer null
        CollectedFile(DebugFeedbackFiles.PREFS, writeReportTempFile(taskId, "prefs.json", json))
    },
    "ANALYTICS" to ReportFileProducer { taskId ->
        val plugin = Snapbug.instance?.getPlugin(SnapbugAnalyticsPlugin::class) ?: return@ReportFileProducer null
        val json = plugin.snapshot()
        if (json.isBlank() || json == "[]") return@ReportFileProducer null
        CollectedFile(DebugFeedbackFiles.ANALYTICS, writeReportTempFile(taskId, "analytics.json", json))
    },
    "NETWORK_BODIES" to ReportFileProducer { taskId ->
        // Snapbug.networkPlugin throws (pluginNotInitialized) rather than returning null when
        // the plugin isn't installed — best-effort producer, so swallow via runCatching.
        val json = runCatching { Snapbug.networkPlugin.snapshot() }.getOrNull()
        if (json.isNullOrBlank() || json == "[]") return@ReportFileProducer null
        CollectedFile(DebugFeedbackFiles.NETWORK, writeReportTempFile(taskId, "network.json", json))
    },
    "LOGS" to ReportFileProducer { taskId ->
        val plugin = Snapbug.instance?.getPlugin(SnapbugLogsPlugin::class) ?: return@ReportFileProducer null
        val lines = plugin.recentLines()
        if (lines.isEmpty()) return@ReportFileProducer null
        val text = lines.joinToString("\n")
        if (text.isBlank()) return@ReportFileProducer null
        CollectedFile(DebugFeedbackFiles.LOGS, writeReportTempFile(taskId, "logs.txt", text))
    },
)

/**
 * Writes [content] to `cacheDir/snapbug-debug-feedback/${taskId}_${name}` (mirrors
 * [io.snapbug.sdk.debugfeedback.internal.ScreenshotCapture]'s cache-dir layout) and
 * returns the absolute path of the written file.
 *
 * Throws if the app [android.content.Context] is not currently bound
 * (see [SnapbugDebugFeedbackSdk.currentAppContext]) or if the write fails — callers
 * (report-file producers) are expected to wrap this in `runCatching`/best-effort,
 * matching [ReportFileCollector]'s failure-tolerant contract.
 */
internal fun writeReportTempFile(taskId: String, name: String, content: String): String {
    val context = SnapbugDebugFeedbackSdk.currentAppContext()
        ?: error("Snapbug: no app context bound — cannot write report temp file")
    val dir = File(context.cacheDir, "snapbug-debug-feedback").apply { mkdirs() }
    val file = File(dir, "${taskId}_$name")
    file.writeText(content)
    return file.absolutePath
}
