package io.snapbug.sdk.debugfeedback

import io.snapbug.reportcore.ReportStore
import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity

/**
 * Runtime configuration for the Debug Feedback SDK.
 *
 * - [enabled]: master switch. Renders the overlay and keeps the timeline recorder running.
 * - [screenNameProvider]: optional lambda returning the current screen id
 *   for timeline / task metadata.
 * - [collectTimeline]: if `true`, attach a ring-buffer recorder that captures events.
 * - [timelineMaxEvents] / [timelineMaxAgeSeconds]: ring buffer bounds. The window is 180 s:
 *   by the time someone notices a bug, taps the bubble and writes a description, a minute
 *   isn't enough and the early context gets evicted.
 * - [appVersion]: optional string included in task metadata.
 * - [shakeToOpen]: shaking the device raises the overlay and opens the menu.
 *   This is the ceiling: with `false` there is no user toggle in the menu at all.
 * - [shakeSensitivity]: how hard the shake must be. `LOW` is the most demanding.
 * - [maxReportStorageBytes]: disk space finished report packages may take. Over the limit the
 *   oldest already-sent packages are deleted; unsent ones are never deleted.
 *   Read once, on the first SDK start in the process.
 */
data class DebugFeedbackConfig(
    val enabled: Boolean = true,
    val screenNameProvider: (() -> String?)? = null,
    val collectTimeline: Boolean = true,
    val timelineMaxEvents: Int = 200,
    val timelineMaxAgeSeconds: Int = 180,
    val appVersion: String? = null,
    val shakeToOpen: Boolean = true,
    val shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM,
    val maxReportStorageBytes: Long = DEFAULT_MAX_REPORT_STORAGE_BYTES,
) {
    companion object {
        /** Default package storage limit: 500 MiB. */
        const val DEFAULT_MAX_REPORT_STORAGE_BYTES: Long = ReportStore.DEFAULT_MAX_BYTES
    }
}
