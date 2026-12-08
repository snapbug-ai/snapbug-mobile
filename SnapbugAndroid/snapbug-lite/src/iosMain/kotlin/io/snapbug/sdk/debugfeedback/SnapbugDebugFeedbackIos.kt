package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.lite.LiteIosReporter
import io.snapbug.sdk.lite.SnapbugLiteIos
import platform.Foundation.NSBundle

/**
 * The iOS entry of `snapbug-lite` — the same object and API as the live SDK and the no-op
 * (`SnapbugDebugFeedbackIos.start(config)`), so a release build swaps the artifact and keeps
 * its call: shake or [openMenu] → screenshot → report sheet → upload to the project's cloud
 * inbox. No overlay bubble, no inspector.
 *
 * Honours the config: `enabled = false` keeps lite off, `shakeToOpen = false` leaves only
 * [openMenu], `screenNameProvider` names the screen in reports. The ingest key is Info.plist
 * `SnapbugKey` (a `sb_pub_…` key; without one lite stays inert and logs why); `SnapbugServer`
 * points at a self-hosted server, `SnapbugShake = NO` turns the shake off.
 */
object SnapbugDebugFeedbackIos {

    /** API parity with the live SDK; lite has no bubble. */
    var alwaysShowBubble: Boolean = false

    @Deprecated("Renamed: the bubble is no longer shown by default at all", ReplaceWith("alwaysShowBubble"))
    var showBubbleOnStart: Boolean
        get() = alwaysShowBubble
        set(value) { alwaysShowBubble = value }

    /**
     * Colors of the report sheet (SNA-272): `ReportSheetTheme.Dark` (graphite), `.Light`, `.System`
     * (follows the device's dark mode) or `ReportSheetTheme.fromAccent(0xFF0A84FF)` — a palette
     * around your brand color, its text kept ≥ 4.5:1. `null` (default) — Info.plist
     * `SnapbugSheetTheme` (`dark` / `light` / `system`) and `SnapbugAccent` (`#RRGGBB`), else
     * graphite. Read each time a sheet opens.
     */
    var sheetTheme: ReportSheetTheme? = null

    /** [sheetTheme], else Info.plist `SnapbugSheetTheme` / `SnapbugAccent`, else graphite. */
    internal fun resolvedSheetTheme(): ReportSheetTheme = sheetTheme
        ?: ReportSheetTheme.fromSettings(
            NSBundle.mainBundle.objectForInfoDictionaryKey("SnapbugSheetTheme"),
            NSBundle.mainBundle.objectForInfoDictionaryKey("SnapbugAccent"),
        )
        ?: ReportSheetTheme.Dark

    /** Starts lite. Call from the main thread. */
    fun start(config: DebugFeedbackConfig = DebugFeedbackConfig()) {
        if (!config.enabled) return
        val info = NSBundle.mainBundle.infoDictionary
        val started = SnapbugLiteIos.start(
            ingestKey = info?.get("SnapbugKey") as? String,
            serverUrl = info?.get("SnapbugServer") as? String,
        )
        if (started) apply(config)
    }

    /** Applies a new config to a started lite: shake on/off, screen names, `enabled`. */
    fun updateConfig(config: DebugFeedbackConfig) {
        if (!SnapbugLiteIos.isStarted) return start(config)
        apply(config)
    }

    /** Stops reacting to shakes and [openMenu]; reports already queued still upload. */
    fun stop() {
        LiteIosReporter.configure(enabled = false, shake = false, screenNameProvider = null)
    }

    /** Opens the report sheet over the current screen — the lite stand-in for the bubble menu. */
    fun openMenu() {
        LiteIosReporter.report()
    }

    private fun apply(config: DebugFeedbackConfig) {
        val plistShake = NSBundle.mainBundle.objectForInfoDictionaryKey("SnapbugShake") as? Boolean ?: true
        LiteIosReporter.configure(
            enabled = config.enabled,
            shake = config.enabled && config.shakeToOpen && plistShake,
            screenNameProvider = config.screenNameProvider,
        )
    }
}
