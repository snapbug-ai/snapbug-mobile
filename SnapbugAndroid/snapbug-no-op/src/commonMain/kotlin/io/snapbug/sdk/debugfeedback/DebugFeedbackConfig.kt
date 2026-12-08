package io.snapbug.sdk.debugfeedback

import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity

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
        /** Лимит хранилища пакетов по умолчанию: 500 МиБ. */
        const val DEFAULT_MAX_REPORT_STORAGE_BYTES: Long = 500L * 1024 * 1024
    }
}
