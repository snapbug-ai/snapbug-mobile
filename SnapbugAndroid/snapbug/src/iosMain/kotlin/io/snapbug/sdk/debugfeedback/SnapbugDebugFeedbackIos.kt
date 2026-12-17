package io.snapbug.sdk.debugfeedback

import io.snapbug.annotation.ReportSheetTheme
import platform.Foundation.NSBundle
import io.snapbug.sdk.debugfeedback.consent.ConsentPolicyBridge
import io.snapbug.sdk.debugfeedback.internal.OverlayWindowController
import io.snapbug.sdk.debugfeedback.overlay.bubbleShownWhenIdle
import io.snapbug.sdk.debugfeedback.recorder.IosLifecycleTimeline
import io.snapbug.sdk.debugfeedback.recorder.TimelineStore
import io.snapbug.sdk.debugfeedback.recorder.UiKitTapCapture
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.shake.IosShakeLifecycle
import io.snapbug.sdk.debugfeedback.shake.ShakeController
import kotlin.concurrent.AtomicReference

/**
 * Public entry point for the Snapbug Debug Feedback SDK on iOS.
 *
 * ```swift
 * // In AppDelegate or SceneDelegate:
 * SnapbugDebugFeedbackIos.shared.start(config: DebugFeedbackConfig(enabled: true))
 * ```
 *
 * Or via the Swift wrapper:
 * ```swift
 * SnapbugDebugFeedback.shared.start()
 * ```
 */
object SnapbugDebugFeedbackIos {

    private val configRef = AtomicReference(DebugFeedbackConfig(enabled = false))
    private var overlayController: OverlayWindowController? = null
    private val shake = ShakeController()

    internal fun shakeController(): ShakeController = shake

    /**
     * Keep the floating bubble on screen all the time (tap — screenshot → report sheet, hold 2 s —
     * recording, drag onto ✕ — hide). Default `false`: no bubble; shake and the
     * home-screen quick action ([openMenu]) open the report sheet, and the bubble shows only
     * while a screen recording runs (red, with a timer; tap — stop). When shake cannot open the
     * report (disabled by the config or by the user, no accelerometer) the bubble stays on screen
     * anyway — it is then the only way in. Either way it hides while a Snapbug screen is in front.
     * Set before [start].
     */
    var alwaysShowBubble: Boolean = false

    @Deprecated("Renamed: the bubble is no longer shown by default at all", ReplaceWith("alwaysShowBubble"))
    var showBubbleOnStart: Boolean
        get() = alwaysShowBubble
        set(value) { alwaysShowBubble = value }

    /**
     * Colors of the report sheet: `ReportSheetTheme.Dark` (graphite), `.Light`, `.System`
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

    /** Start the debug feedback overlay. Call from the main thread. */
    fun start(config: DebugFeedbackConfig = DebugFeedbackConfig()) {
        configRef.value = config
        // Storage and the package queue are one per process; a repeated start doesn't recreate them.
        if (config.enabled) {
            ReportsRuntime.start(config)
            // A run on a report awaits a decision: the banner leads to the run screen.
            io.snapbug.sdk.debugfeedback.flow.DecisionBanner.start()
        }
        // Best-effort, idempotent: subscribes to the plugin's policy updates so
        // a `ToDevice.policy` response is decoded and cached as soon as it
        // arrives, ahead of the next report being built.
        ConsentPolicyBridge.attach()
        if (config.enabled && config.collectTimeline) {
            TimelineStore.configure(
                maxEvents = config.timelineMaxEvents,
                maxAgeSeconds = config.timelineMaxAgeSeconds,
                screenNameProvider = config.screenNameProvider,
            )
            IosLifecycleTimeline.start()
            UiKitTapCapture.start()
        } else {
            IosLifecycleTimeline.stop()
            UiKitTapCapture.stop()
            TimelineStore.shutdown()
        }
        if (config.enabled) {
            if (overlayController == null) {
                overlayController = OverlayWindowController(
                    configProvider = { configRef.value },
                    // Without shake (host disabled it, sheet toggle, no accelerometer) the bubble is
                    // the only entry point: RN/Flutter on iOS have no quick action. Read on every
                    // visibility decision, so the shake toggle in the sheet takes effect as soon as it closes.
                    alwaysShowBubble = { bubbleShownWhenIdle(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay()) },
                )
            }
            shake.configure(config) { overlayController?.openShakeChooser() }
            IosShakeLifecycle.start(shake)
            // The bubble window is always created, but it's only visible with alwaysShowBubble,
            // without shake, or during recording (OverlayWindowController.applyBubbleVisibility).
            overlayController?.show()
        } else {
            overlayController?.hide()
            IosShakeLifecycle.stop()
            shake.shutdown()
        }
    }

    /** Update the configuration at runtime. */
    fun updateConfig(config: DebugFeedbackConfig) {
        configRef.value = config
        // The host may have started with the SDK disabled and enabled it only here.
        if (config.enabled) ReportsRuntime.start(config)
        if (!config.enabled) {
            overlayController?.hide()
            IosShakeLifecycle.stop()
            shake.shutdown()
        } else {
            shake.configure(config) { overlayController?.openShakeChooser() }
            IosShakeLifecycle.start(shake)
        }
    }

    /** Stop and remove the overlay. */
    fun stop() {
        IosLifecycleTimeline.stop()
        UiKitTapCapture.stop()
        TimelineStore.shutdown()
        IosShakeLifecycle.stop()
        shake.shutdown()
        overlayController?.hide()
        overlayController = null
    }

    /**
     * Programmatically start the screenshot → report sheet flow, exactly as if the
     * user tapped the overlay bubble. Intended for test
     * automation (simulator taps cannot reach the non-key overlay window).
     * Call from the main thread after [start].
     */
    fun triggerScreenshotFlow() {
        overlayController?.triggerScreenshot()
    }

    /**
     * Opens the report programmatically — screenshot → report sheet, the same as a tap on the
     * overlay bubble (the bubble has no menu; the name stays for API
     * stability). Backs shake and the iOS home-screen quick action.
     * No-op when the overlay is disabled (FAB hidden). Call from the main thread.
     */
    fun openMenu() {
        overlayController?.openMenu()
    }

    internal fun currentConfig(): DebugFeedbackConfig = configRef.value
}
