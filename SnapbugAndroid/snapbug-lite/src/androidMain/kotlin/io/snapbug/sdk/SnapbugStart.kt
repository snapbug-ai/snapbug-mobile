package io.snapbug.sdk

import io.snapbug.annotation.ReportSheetTheme
import android.app.Activity
import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity
import io.snapbug.sdk.lite.LiteController

/**
 * `snapbug-lite` public API surface. It must stay in lock-step with the real
 * (`snapbug-all`) and no-op (`snapbug-all-no-op`) `SnapbugStart.kt` twins — a consumer
 * only ever has ONE of the three on the classpath at a time
 * (`debugImplementation(snapbug)` / `releaseImplementation(snapbug-lite)`), so a missing
 * declaration here is a compile error in release builds only.
 *
 * Real implementation lives in [LiteController] (`Task 7`): shake/`report()` → screenshot →
 * shared annotation editor → HTTPS upload, via a durable on-device queue.
 */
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

    /**
     * API parity only — `snapbug-lite` ignores this. Lite reads its own ingest key from
     * `<meta-data android:name="ai.snapbug.KEY">` via [io.snapbug.sdk.lite.LiteConfig]; there
     * is no lobby/inspector in a lite release build to join a project with.
     */
    var projectKey: String? = null

    /** API parity only — `snapbug-lite` ignores this: a lite build has no relay pairing. */
    var ownRelayHost: String? = null

    fun crashReporter(configure: CrashReporterNoOpConfig.() -> Unit) {}
    fun database(configure: DatabaseNoOpConfig.() -> Unit) {}
    fun debugFeedback(configure: DebugFeedbackNoOpConfig.() -> Unit) {
        debugFeedbackConfig.apply(configure)
    }

    /** Lite honours only `sheetTheme` of it (SNA-272); the rest is API parity. */
    internal val debugFeedbackConfig = DebugFeedbackNoOpConfig()
    fun deeplinks(configure: DeeplinksNoOpConfig.() -> Unit) {}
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
     * Colors of the report sheet (SNA-272): `ReportSheetTheme.Dark` (graphite), `.Light`, `.System`
     * (follows the device's dark mode) or `ReportSheetTheme.fromAccent(0xFF0A84FF)` — a palette
     * around your brand color, its text kept ≥ 4.5:1. The accent also tints the annotation editor.
     * `null` (default) — `<meta-data>` `ai.snapbug.SHEET_THEME` / `ai.snapbug.ACCENT`, else graphite.
     */
    var sheetTheme: ReportSheetTheme? = null
}

/**
 * Lite: screenshot + annotation + text → HTTPS upload. `configure` is accepted for API parity
 * with the real/no-op `SnapbugStart.kt` twins but ignored — every lite plugin is already a
 * no-op (see this module's `commonMain` dependencies), so there is nothing left to configure
 * beyond [LiteConfig]'s own `<meta-data>`-driven ingest key/server/shake/screenshot-prompt —
 * except `debugFeedback { sheetTheme = … }`, the report sheet's colors (SNA-272).
 */
fun Snapbug.Companion.start(
    activity: Activity,
    configure: SnapbugStartConfig.() -> Unit = {},
) {
    val config = SnapbugStartConfig().apply(configure)
    LiteController.codeSheetTheme = config.debugFeedbackConfig.sheetTheme
    LiteController.start(activity)
}

/** Lite: captures the currently-resumed activity's screen and opens the bug-report flow. */
fun Snapbug.Companion.report() {
    LiteController.report()
}
