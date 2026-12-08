@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.collect.collectPrefsJson
import io.snapbug.sdk.network.core.networkPlugin
import io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin
import io.snapbug.sdk.plugins.debugfeedback.DebugFeedbackFiles
import io.snapbug.sdk.plugins.logs.SnapbugLogsPlugin
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.writeToFile

/**
 * iOS twin of the androidMain `reportFileProducers()`. ONE shared map, used by BOTH
 * iOS send flows (screenshot: [io.snapbug.sdk.debugfeedback.internal.OverlayWindow], video:
 * [io.snapbug.sdk.debugfeedback.video.VideoFlowViewController]) so they can never drift.
 * Best-effort: every producer returns null on any problem.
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
 * Writes [content] to `NSTemporaryDirectory()/snapbug-debug-feedback/${taskId}_${name}`
 * (mirrors the temp-dir layout already used by
 * [io.snapbug.sdk.debugfeedback.internal.OverlayWindow] and
 * [io.snapbug.sdk.debugfeedback.video.VideoFlowViewController]) and returns the absolute
 * path of the written file.
 *
 * Throws on failure — callers (report-file producers) are expected to wrap this in
 * `runCatching`/best-effort, matching [ReportFileCollector]'s failure-tolerant contract.
 */
internal fun writeReportTempFile(taskId: String, name: String, content: String): String {
    val dir = NSTemporaryDirectory() + "snapbug-debug-feedback/"
    NSFileManager.defaultManager.createDirectoryAtPath(
        dir, withIntermediateDirectories = true, attributes = null, error = null,
    )
    val path = "$dir${taskId}_$name"
    val bytes = content.encodeToByteArray()
    val nsData = bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
    }
    val ok = nsData.writeToFile(path, atomically = true)
    if (!ok) error("Snapbug: failed to write report temp file $path")
    return path
}
