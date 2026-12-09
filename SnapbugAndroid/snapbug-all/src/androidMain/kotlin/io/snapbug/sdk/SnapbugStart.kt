package io.snapbug.sdk

import android.app.Activity
import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.database.core.SnapbugDatabase
import io.snapbug.sdk.database.core.SnapbugDatabaseConfig
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity
import io.snapbug.sdk.network.core.SnapbugNetwork
import io.snapbug.sdk.plugins.analytics.SnapbugAnalytics
import io.snapbug.sdk.plugins.crashreporter.SnapbugCrashReporter
import io.snapbug.sdk.plugins.crashreporter.SnapbugCrashReporterConfig
import io.snapbug.sdk.plugins.dashboard.SnapbugDashboard
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedback
import io.snapbug.sdk.plugins.deeplinks.SnapbugDeeplinks
import io.snapbug.sdk.plugins.deeplinks.SnapbugDeeplinksConfig
import io.snapbug.sdk.plugins.device.SnapbugDevice
import io.snapbug.sdk.plugins.files.SnapbugFiles
import io.snapbug.sdk.plugins.logs.SnapbugLogs
import io.snapbug.sdk.plugins.performance.SnapbugPerformance
import io.snapbug.sdk.plugins.sharedprefs.SnapbugPreferences
import io.snapbug.sdk.transport.webrtc.WebRtcTransport

/**
 * Overlay rendering mode for the debug feedback button.
 */
enum class OverlayMode {
    /**
     * Default. Shake, the overlay notification's buttons and the app-icon shortcut open the
     * report sheet (screenshot of the current screen). A floating system bubble shows only while
     * a screen recording runs (red, with a timer; tap — stop), or all the time with
     * [DebugFeedbackConfigBuilder.alwaysShowBubble] — and also when shake cannot open the report
     * (`shakeToOpen = false`, the user turned shake off in the sheet, no accelerometer), since
     * the bubble is then the only reliable way in. Drawing the bubble needs the
     * SYSTEM_ALERT_WINDOW permission (asked when the bubble is first needed); without it the
     * overlay service still runs and shake / notification / shortcut still open the report.
     */
    BUBBLE,
    /** Compose FAB — no permissions, but requires [Snapbug.Overlay] in Compose tree. */
    FAB,
    /** No overlay UI — data collection only. */
    NONE,
}

/**
 * Configuration for [Snapbug.start].
 *
 * All plugins are enabled by default. Disable individual plugins
 * or customise them via the DSL:
 *
 * ```kotlin
 * Snapbug.start(this) {
 *     overlay = OverlayMode.BUBBLE
 *     crashReporter { catchFatalErrors = true }
 *     debugFeedback { screenNameProvider = { "Home" } }
 *     network = false
 * }
 * ```
 */
class SnapbugStartConfig internal constructor() {
    /** How the debug button is rendered. Default: [OverlayMode.BUBBLE]. */
    var overlay: OverlayMode = OverlayMode.BUBBLE

    /** Register a Home Screen app-icon shortcut ("Snapbug") that opens the report sheet.
     *  Only applies to [OverlayMode.BUBBLE]. Default: true. */
    var registerHomeScreenShortcut: Boolean = true

    /**
     * Project key (`sb_pub_…`, from the desktop's project settings — the same key as the
     * release inbox). With it the phone joins its project's lobby and connects to whichever
     * desktop claimed it, without QR or code. Falls back to `<meta-data android:name=
     * "ai.snapbug.KEY">` when left null. Null and no meta-data — pairing as before.
     */
    var projectKey: String? = null

    /**
     * Your organization's own relay (self-hosted Snapbug, e.g. `"snapbug.corp.example:443"`).
     * A typed room code and the project lobby then go only there, never to the public
     * `license.snapbug.ai`; a scanned QR code still connects wherever it points. Falls back to
     * `<meta-data android:name="ai.snapbug.RELAY">` when left null.
     */
    var ownRelayHost: String? = null

    // Plugin toggles (all on by default)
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

    // Plugin configurators
    internal var crashReporterConfigure: (SnapbugCrashReporterConfig.() -> Unit)? = null
    internal var databaseConfigure: (SnapbugDatabaseConfig.() -> Unit)? = null
    internal var deeplinksConfigure: (SnapbugDeeplinksConfig.() -> Unit)? = null
    internal var debugFeedbackBuilder = DebugFeedbackConfigBuilder()

    /** Configure the crash reporter plugin. */
    fun crashReporter(configure: SnapbugCrashReporterConfig.() -> Unit) {
        crashReporterConfigure = configure
    }

    /** Configure the database plugin (e.g. call `room()` inside). */
    fun database(configure: SnapbugDatabaseConfig.() -> Unit) {
        databaseConfigure = configure
    }

    /** Declare the app's deeplinks so the inspector's Deeplinks tab can trigger them. */
    fun deeplinks(configure: SnapbugDeeplinksConfig.() -> Unit) {
        deeplinksConfigure = configure
    }

    /** Configure the debug feedback overlay. */
    fun debugFeedback(configure: DebugFeedbackConfigBuilder.() -> Unit) {
        debugFeedbackBuilder.apply(configure)
    }
}

/** Mutable builder for [DebugFeedbackConfig]. */
class DebugFeedbackConfigBuilder internal constructor() {
    var enabled: Boolean = true
    var screenNameProvider: (() -> String?)? = null
    var collectTimeline: Boolean = true
    var timelineMaxEvents: Int = 200
    var timelineMaxAgeSeconds: Int = 180
    var appVersion: String? = null

    /** Встряхивание устройства открывает шторку отчёта (снимок экрана).
     *  Only applies to [OverlayMode.BUBBLE]. Default: true. */
    var shakeToOpen: Boolean = true

    /** Насколько сильно надо тряхнуть. `LOW` — самый требовательный. Default: MEDIUM. */
    var shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM

    /**
     * Keep the floating bubble on screen all the time (tap — screenshot → report sheet, hold
     * 2 s — screen recording, drag onto ✕ — hide). Default `false` (SNA-271): no bubble; shake,
     * the notification's buttons and the app-icon shortcut open the report sheet, and the bubble
     * appears only while recording. With shake unavailable (`shakeToOpen = false`, turned off
     * by the user, no accelerometer) the bubble stays on screen regardless — it is then the only
     * reliable way in. Either way it hides while a Snapbug screen (the sheet, the editor…) is in
     * front. Only applies to [OverlayMode.BUBBLE].
     */
    var alwaysShowBubble: Boolean = false

    /** Old name of [alwaysShowBubble] (≤ 1.0.8: «show at start even though shake can raise it»). */
    @Deprecated("Renamed: the bubble is no longer shown by default at all", ReplaceWith("alwaysShowBubble"))
    var showBubbleOnStart: Boolean by this::alwaysShowBubble

    /**
     * Colors of the report sheet (SNA-272): `ReportSheetTheme.Dark` (graphite), `.Light`, `.System`
     * (follows the device's dark mode) or `ReportSheetTheme.fromAccent(0xFF0A84FF)` — a palette
     * around your brand color, its text kept ≥ 4.5:1. The accent also tints the annotation editor.
     * `null` (default) — `<meta-data>` `ai.snapbug.SHEET_THEME` / `ai.snapbug.ACCENT`, else graphite.
     */
    var sheetTheme: ReportSheetTheme? = null

    internal fun build() = DebugFeedbackConfig(
        enabled = enabled,
        screenNameProvider = screenNameProvider,
        collectTimeline = collectTimeline,
        timelineMaxEvents = timelineMaxEvents,
        timelineMaxAgeSeconds = timelineMaxAgeSeconds,
        appVersion = appVersion,
        shakeToOpen = shakeToOpen,
        shakeSensitivity = shakeSensitivity,
    )
}

/**
 * One-line SDK initialisation. Installs all enabled plugins,
 * sets up the debug feedback overlay, and starts data collection.
 *
 * ```kotlin
 * // All defaults — one line
 * Snapbug.start(this)
 *
 * // With customisation
 * Snapbug.start(this) {
 *     overlay = OverlayMode.BUBBLE
 *     crashReporter { catchFatalErrors = true }
 *     debugFeedback { screenNameProvider = { currentScreen } }
 * }
 * ```
 */
fun Snapbug.Companion.start(
    activity: Activity,
    configure: SnapbugStartConfig.() -> Unit = {},
) {
    if (activity is SnapbugOwnUi && Snapbug.instance != null) return

    val config = SnapbugStartConfig().apply(configure)

    // start() зовут из Activity.onCreate, а поворот экрана пересоздаёт Activity. Ядро SDK —
    // клиент с циклом переподключения — одно на процесс: каждый повторный startSnapbug
    // создавал ещё один клиент, а прежние никто не останавливал. Они продолжали стучаться в
    // сохранённую комнату (и после ввода нового кода — в старую), по попытке в несколько
    // секунд каждый, выбивая друг друга из комнаты. Оверлей ниже по-прежнему
    // переинициализируется на каждый вызов: ему нужна текущая Activity.
    if (Snapbug.instance == null) startSnapbugCore(activity, config)

    if (config.debugFeedback) {
        // Shake arms the BUBBLE overlay only. FAB and NONE hosts asked for no
        // SDK-drawn overlay button, so a shake must not raise one anyway.
        val dfConfig = config.debugFeedbackBuilder.build()
            .let { if (config.overlay == OverlayMode.BUBBLE) it else it.copy(shakeToOpen = false) }
        SnapbugDebugFeedbackSdk.init(activity, dfConfig)
        // Only when set: a theme assigned to SnapbugDebugFeedbackSdk.sheetTheme directly survives start().
        config.debugFeedbackBuilder.sheetTheme?.let { SnapbugDebugFeedbackSdk.sheetTheme = it }

        when (config.overlay) {
            OverlayMode.BUBBLE -> {
                // SNA-271: по умолчанию пузыря нет — сервис оверлея держит уведомление с
                // кнопками (вход без шейка: эмулятор, планшет) и запись, пузырь рисуется только
                // на время записи. alwaysShowBubble — пузырь всё время, как раньше.
                SnapbugDebugFeedbackSdk.alwaysShowBubble = config.debugFeedbackBuilder.alwaysShowBubble
                // start() повторяется на каждом onCreate, поворот экрана тоже. Закрытый
                // пользователем оверлей отсюда не поднимаем: вернуть его — дело шейка,
                // ярлыка или явного startOverlay() хоста.
                SnapbugDebugFeedbackSdk.startOverlayUnlessDismissed(activity)
                if (config.registerHomeScreenShortcut && dfConfig.enabled) {
                    SnapbugDebugFeedbackSdk.registerHomeScreenShortcut(activity)
                }
            }
            OverlayMode.FAB, OverlayMode.NONE -> { /* user handles Overlay() or nothing */ }
        }
    }
}

/**
 * Opens the bug-report flow (screenshot → annotate → send) — the same screen a shake
 * opens. No-op before [Snapbug.Companion.start]: if the SDK was never started there is no
 * current Activity to raise the overlay on, so this silently returns.
 *
 * ```kotlin
 * Snapbug.report()
 * ```
 */
fun Snapbug.Companion.report() {
    SnapbugDebugFeedbackSdk.openReport()
}

/** Explicit `projectKey`, else `<meta-data ai.snapbug.KEY>` (same key as snapbug-lite). Only `sb_pub_…`: a secret key must never ship. */
internal fun resolveProjectKey(explicit: String?, meta: (String) -> Any?): String? =
    (explicit?.trim()?.takeIf { it.isNotEmpty() } ?: meta("ai.snapbug.KEY")?.toString()?.trim())
        ?.takeIf { it.startsWith("sb_pub_") }

/** Explicit `ownRelayHost`, else `<meta-data ai.snapbug.RELAY>`; blank — none (public relays). */
internal fun resolveOwnRelayHost(explicit: String?, meta: (String) -> Any?): String? =
    (explicit ?: meta("ai.snapbug.RELAY")?.toString())?.trim()?.takeIf { it.isNotEmpty() }

/** Ядро SDK: клиент, транспорт и плагины. Только из [start] и только один раз на процесс. */
private fun startSnapbugCore(activity: Activity, config: SnapbugStartConfig) {
    val metaData = runCatching {
        activity.packageManager
            .getApplicationInfo(activity.packageName, android.content.pm.PackageManager.GET_META_DATA)
            .metaData
    }.getOrNull()

    startSnapbug(SnapbugContext(activity)) {
        // Wire WebRTC transport for P2P DataChannel connections
        webRtcTransport = WebRtcTransportAdapter(
            WebRtcTransport()
        )
        projectKey = resolveProjectKey(config.projectKey) { metaData?.get(it) }
        ownRelayHost = resolveOwnRelayHost(config.ownRelayHost) { metaData?.get(it) }

        if (config.debugFeedback) install(SnapbugDebugFeedback)
        if (config.analytics) install(SnapbugAnalytics)
        if (config.crashReporter) {
            install(SnapbugCrashReporter) {
                config.crashReporterConfigure?.invoke(this)
            }
        }
        if (config.device) install(SnapbugDevice)
        if (config.network) install(SnapbugNetwork)
        if (config.deeplinks) {
            install(SnapbugDeeplinks) {
                config.deeplinksConfigure?.invoke(this)
            }
        }
        if (config.database) {
            install(SnapbugDatabase) {
                config.databaseConfigure?.invoke(this)
            }
        }
        if (config.logs) install(SnapbugLogs)
        if (config.files) install(SnapbugFiles)
        if (config.preferences) install(SnapbugPreferences)
        if (config.dashboard) install(SnapbugDashboard)
        if (config.performance) install(SnapbugPerformance)
    }
}
