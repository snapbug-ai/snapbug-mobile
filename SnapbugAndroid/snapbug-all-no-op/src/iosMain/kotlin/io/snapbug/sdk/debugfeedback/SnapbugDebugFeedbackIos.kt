package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.ReportSheetTheme
/**
 * No-op implementation of the iOS Debug Feedback SDK.
 * All methods are empty. Use this in release builds.
 */
object SnapbugDebugFeedbackIos {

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

    @Suppress("UNUSED_PARAMETER")
    fun start(config: DebugFeedbackConfig = DebugFeedbackConfig()) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun updateConfig(config: DebugFeedbackConfig) = Unit

    fun stop() = Unit

    /** No-op parity with the real SDK. */
    fun openMenu() = Unit
}
