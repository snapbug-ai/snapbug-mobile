package io.snapbug.sdk

import io.snapbug.annotation.ReportSheetTheme
import android.app.Activity
import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity
enum class OverlayMode { BUBBLE, FAB, NONE }

class SnapbugStartConfig internal constructor() {
    var overlay: OverlayMode = OverlayMode.BUBBLE
    var registerHomeScreenShortcut: Boolean = true
    var analytics: Boolean = true
    var crashReporter: Boolean = true
    var device: Boolean = true
    var network: Boolean = true
    var debugFeedback: Boolean = true
    var deeplinks: Boolean = true
    var database: Boolean = true
    var logs: Boolean = true
    var files: Boolean = true
    var preferences: Boolean = true
    var dashboard: Boolean = true
    var performance: Boolean = true

    /** No-op twin of the live SDK's `projectKey` — same public API, does nothing. */
    var projectKey: String? = null

    /** No-op twin of the live SDK's `ownRelayHost` — same public API, does nothing. */
    var ownRelayHost: String? = null

    fun crashReporter(configure: CrashReporterNoOpConfig.() -> Unit) {}
    fun database(configure: DatabaseNoOpConfig.() -> Unit) {}
    fun debugFeedback(configure: DebugFeedbackNoOpConfig.() -> Unit) {}
    fun deeplinks(configure: DeeplinksNoOpConfig.() -> Unit) {}
    fun network(configure: NetworkNoOpConfig.() -> Unit) {}
}

/** No-op stub matching [SnapbugDeeplinksConfig] API surface. */
class DeeplinksNoOpConfig {
    fun deeplink(
        link: String,
        label: String? = null,
        description: String? = null,
        block: DeeplinkNoOpBuilder.() -> Unit = {},
    ) {}
}

/** No-op stub matching [DeeplinkBuilder] API surface. */
class DeeplinkNoOpBuilder {
    var label: String? = null
    var description: String? = null
    fun param(name: String, autoComplete: List<String> = emptyList()) = Unit
}

/** No-op stub matching [SnapbugNetworkConfig] API surface. */
class NetworkNoOpConfig {
    var badQualityConfig: io.snapbug.sdk.network.core.model.BadQualityConfig? = null
    val mocks = mutableListOf<io.snapbug.sdk.network.core.model.MockNetworkResponse>()
    var captureImageBytes: Boolean = true
    var maxImageBytesSize: Long = 512_000L
    val redactHeaders: MutableSet<String> = mutableSetOf()
    val redactFields: MutableSet<String> = mutableSetOf()
}

/** No-op stub matching [SnapbugCrashReporterConfig] API surface. */
class CrashReporterNoOpConfig {
    var catchFatalErrors: Boolean = false
}

/** No-op stub matching [SnapbugDatabaseConfig] API surface. */
class DatabaseNoOpConfig {
    fun room(block: DatabaseRoomNoOpConfig.() -> Unit = {}) {}
}

/** No-op stub matching [SnapbugRoomDatabaseConfig] API surface. */
class DatabaseRoomNoOpConfig {
    fun path(path: String) = Unit
}

/** No-op stub matching [DebugFeedbackConfigBuilder] API surface. */
class DebugFeedbackNoOpConfig {
    var enabled: Boolean = true
    var screenNameProvider: (() -> String?)? = null
    var collectTimeline: Boolean = true
    var timelineMaxEvents: Int = 200
    var timelineMaxAgeSeconds: Int = 180
    var appVersion: String? = null
    var shakeToOpen: Boolean = true
    var shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM
    var alwaysShowBubble: Boolean = false

    @Deprecated("Renamed: the bubble is no longer shown by default at all", ReplaceWith("alwaysShowBubble"))
    var showBubbleOnStart: Boolean by this::alwaysShowBubble

    /**
     * Colors of the report sheet: `ReportSheetTheme.Dark` (graphite), `.Light`, `.System`
     * (follows the device's dark mode) or `ReportSheetTheme.fromAccent(0xFF0A84FF)` — a palette
     * around your brand color, its text kept ≥ 4.5:1. The accent also tints the annotation editor.
     * `null` (default) — `<meta-data>` `ai.snapbug.SHEET_THEME` / `ai.snapbug.ACCENT`, else graphite.
     */
    var sheetTheme: ReportSheetTheme? = null
}

/** No-op: does nothing in release builds. */
fun Snapbug.Companion.start(
    activity: Activity,
    configure: SnapbugStartConfig.() -> Unit = {},
) {
    // no-op
}

/** No-op: does nothing in release builds. */
fun Snapbug.Companion.report() {
    // no-op
}
