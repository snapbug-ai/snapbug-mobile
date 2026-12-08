package io.snapbug.sdk.plugins.crashreporter.model

import kotlinx.serialization.Serializable

/**
 * The context fields are optional on the wire: older SDKs never send them, and an older
 * inspector ignores them.
 *
 * @property threadName the thread that threw, e.g. `main`.
 * @property appVersion the app version at crash time, e.g. `1.2.0 (42)`. The crash reaches the
 * inspector only on the next connection, possibly after an update, so the current version the
 * device plugin reports can differ from the one that crashed.
 * @property deviceModel e.g. `Google Pixel 9` / `iPhone15,2`.
 * @property osVersion e.g. `Android 15 (API 35)` / `iOS 18.2`.
 * @property screen the screen in the foreground when the app crashed (Android: Activity class).
 */
@Serializable
data class CrashReportDataModel(
    val crashId: String,
    val timestamp: Long,
    val exceptionType: String,
    val exceptionMessage: String,
    val stackTrace: String,
    val threadName: String? = null,
    val appVersion: String? = null,
    val deviceModel: String? = null,
    val osVersion: String? = null,
    val screen: String? = null,
)
