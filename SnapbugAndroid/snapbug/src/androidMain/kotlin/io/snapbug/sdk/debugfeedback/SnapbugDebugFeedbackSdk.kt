package io.snapbug.sdk.debugfeedback

import io.snapbug.sdk.R
import io.snapbug.annotation.ReportSheetTheme
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import io.snapbug.sdk.debugfeedback.consent.ConsentPolicyBridge
import io.snapbug.sdk.debugfeedback.internal.DebugFeedbackOverlayImpl
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.overlay.FloatingBubbleService
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.overlay.OverlayPermissionHelper
import io.snapbug.sdk.debugfeedback.overlay.bubbleShownWhenIdle
import io.snapbug.sdk.debugfeedback.overlay.overlayPermissionNeededAtStart
import io.snapbug.sdk.debugfeedback.overlay.pendingEntryFresh
import io.snapbug.sdk.debugfeedback.video.RecorderActivity
import io.snapbug.sdk.debugfeedback.platform.initFileSystem
import io.snapbug.sdk.debugfeedback.recorder.TimelineRecorder
import io.snapbug.sdk.debugfeedback.recorder.TimelineStore
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.shake.ShakeController
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Public entry point for the Snapbug Debug Feedback SDK.
 *
 * Wiring:
 * ```
 * // MainActivity.onCreate
 * SnapbugDebugFeedbackSdk.init(this, DebugFeedbackConfig(enabled = BuildConfig.DEBUG))
 *
 * // Root @Composable
 * SnapbugDebugFeedbackSdk.Overlay()
 * ```
 */
object SnapbugDebugFeedbackSdk {

    private val configRef = AtomicReference(DebugFeedbackConfig(enabled = false))
    private val activityRef = AtomicReference<WeakReference<Activity>?>(null)
    /** The host's last screen (never [SnapbugOwnUi]); the bubble captures it, see [captureTarget]. */
    private val hostActivityRef = AtomicReference<WeakReference<Activity>?>(null)
    private val appContextRef = AtomicReference<Context?>(null)
    private val recorderRef = AtomicReference<TimelineRecorder?>(null)
    private val overlayPending = AtomicBoolean(false)
    private val hostForeground = AtomicBoolean(false)
    private val shortcutRegistered = AtomicBoolean(false)

    /**
     * The user closed the overlay ("Close" in the bubble menu or "Exit" in the notification).
     * [startOverlayUnlessDismissed] respects it; explicit paths (shake, the app-icon shortcut,
     * [startOverlay]) clear it.
     */
    private val overlayClosedByUser = AtomicBoolean(false)
    private var lifecycleCallbackRegistered = false
    private val shake = ShakeController()

    /**
     * Action to run once the host screen resumes. Entry points without the host in front
     * (notification actions, the app-icon shortcut, cold start) go through
     * [SnapbugShortcutActivity], which brings the host forward first.
     */
    private val pendingEntry = AtomicReference<PendingEntry?>(null)

    /**
     * Recording stopped while no screen could be opened (duration limit hit in the background
     * without "draw over other apps"): the video sheet opens on the host's next resume.
     */
    private val videoSheetPending = AtomicBoolean(false)

    /**
     * The automatic start already asked for "draw over other apps" in this process.
     * `Snapbug.start()` runs on every `onCreate` (rotation too), so a denial must not reopen
     * the settings screen each time. Explicit paths ([startOverlay], the shake toggle) still ask.
     */
    private val overlayPermissionAsked = AtomicBoolean(false)

    /**
     * Keep the floating bubble on screen the whole time (`true`), or show it only while a screen
     * recording runs (`false`, the default). In the default mode a shake, the
     * notification's actions and the app-icon shortcut open the report sheet directly; the
     * bubble appears red with a timer while recording (tap — stop) and goes away afterwards.
     * When shake cannot open the report the bubble stays on screen anyway ([bubbleShownAtRest]).
     * Set before [startOverlay]; `Snapbug.start { debugFeedback { alwaysShowBubble = … } }` sets it.
     */
    var alwaysShowBubble: Boolean = false

    /**
     * Colors of the report sheet: [ReportSheetTheme.Dark] (graphite), [ReportSheetTheme.Light],
     * [ReportSheetTheme.System] or [ReportSheetTheme.fromAccent]. `null` (default) — the app's
     * `<meta-data>` `ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`) and `ai.snapbug.ACCENT`
     * (`#RRGGBB`), else graphite. Read each time a sheet opens; the accent also tints the editor.
     * `Snapbug.start { debugFeedback { sheetTheme = … } }` sets it.
     */
    var sheetTheme: ReportSheetTheme? = null

    /** Theme from the host's `<meta-data>`, read once per process. */
    @Volatile private var metaSheetTheme: Result<ReportSheetTheme?>? = null

    internal fun resolvedSheetTheme(context: Context): ReportSheetTheme {
        sheetTheme?.let { return it }
        val meta = metaSheetTheme ?: runCatching {
            val bundle = context.packageManager
                .getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
                .metaData
            @Suppress("DEPRECATION")
            ReportSheetTheme.fromSettings(bundle?.get(META_SHEET_THEME), bundle?.get(META_ACCENT))
        }.also { metaSheetTheme = it }
        return meta.getOrNull() ?: ReportSheetTheme.Dark
    }

    private const val META_SHEET_THEME = "ai.snapbug.SHEET_THEME"
    private const val META_ACCENT = "ai.snapbug.ACCENT"

    /**
     * Whether the bubble stays on screen without a recording: [alwaysShowBubble], or shake cannot
     * open the report (disabled by the host or the user, no accelerometer), in which case the
     * bubble is the only reliable entry. Evaluated on every visibility decision, so the shake
     * toggle takes effect immediately.
     */
    internal fun bubbleShownAtRest(): Boolean =
        bubbleShownWhenIdle(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay())

    /** Initialises the SDK. Call as early as possible in `Activity.onCreate`. */
    fun init(activity: Activity, config: DebugFeedbackConfig = DebugFeedbackConfig()) {
        // Must run first: reportStoreDir is derived from this context.
        initFileSystem(activity.applicationContext)
        // Idempotent: the store and the package queue are per process.
        if (config.enabled) {
            ReportsRuntime.start(config)
            io.snapbug.sdk.debugfeedback.flow.DecisionNotifier.start(activity)
        }
        configRef.set(config)
        activityRef.set(WeakReference(activity))
        if (activity !is SnapbugOwnUi) hostActivityRef.set(WeakReference(activity))
        appContextRef.set(activity.applicationContext)
        // Registered here rather than only on the overlay-permission path: the
        // callbacks keep activityRef pointing at whatever is actually on screen
        // (init() alone pins it to the launch Activity forever) and track whether
        // the host app is foreground at all, which the screenshot path needs.
        registerLifecycleCallbackIfNeeded(activity)
        // Seed the flag: a host that calls start() from an already-resumed
        // Activity gets no onActivityResumed until it navigates, and would
        // otherwise look backgrounded to the screenshot path.
        if (activity is LifecycleOwner) {
            hostForeground.set(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }

        // Detach any previous recorder (re-init / rotation).
        recorderRef.getAndSet(null)?.detach()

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
            val recorder = TimelineRecorder()
            recorder.attach(activity)
            recorderRef.set(recorder)
        } else {
            TimelineStore.shutdown()
        }

        // The callback already arrives on the main Looper; runOnUiThread in openShakeChooser() is a
        // free safety net in case that changes.
        shake.configure(config) { openShakeChooser() }
        if (hostForeground.get()) shake.onHostForeground()
    }

    /**
     * Replace the current config at runtime (e.g. to disable the overlay).
     *
     * The `OverlayMode` gate that forces `shakeToOpen = false` for `FAB`/`NONE` hosts lives
     * in the caller (`snapbug-all`'s `Snapbug.Companion.start()`), not in this type or in
     * [DebugFeedbackConfig] itself — this module has no `OverlayMode` dependency. A host
     * that started with `OverlayMode.NONE` and later calls `updateConfig(DebugFeedbackConfig())`
     * (or any config with `shakeToOpen = true`) re-arms shake directly, bypassing that gate
     * and getting back the overlay-raising behaviour it removed.
     */
    fun updateConfig(config: DebugFeedbackConfig) {
        configRef.set(config)
        if (config.enabled) ReportsRuntime.start(config)
        shake.configure(config) { openShakeChooser() }
    }

    internal fun currentConfig(): DebugFeedbackConfig = configRef.get()
    internal fun currentActivity(): Activity? = activityRef.get()?.get()

    /**
     * What a bubble tap captures: the current screen, or the host's last screen if a Snapbug
     * screen was the last to resume, so the capture never shows our own UI.
     */
    internal fun captureTarget(): Activity? =
        currentActivity()?.takeIf { it !is SnapbugOwnUi } ?: hostActivityRef.get()?.get()

    /** A Snapbug screen is in front; the bubble is hidden meanwhile. */
    internal fun isOwnUiInFront(): Boolean = hostForeground.get() && currentActivity() is SnapbugOwnUi

    /**
     * Opens the bug-report flow (screenshot → report sheet → send) — exactly what the shake
     * gesture does. No-op before [init] (no current Activity yet).
     */
    fun openReport() {
        val target = currentActivity() ?: return
        // A Snapbug screen is in front: a capture would show our own UI, not the app.
        if (target is SnapbugOwnUi) return
        // Ignore shake while recording: the sheet would cover the "Stop" bubble and end up in the video.
        if (FloatingBubbleService.isCapturing()) return
        target.runOnUiThread { raiseOverlayAndOpenReport(target) }
    }

    /**
     * Shake: the same guards as [openReport], but after the screenshot a chooser
     * (Screenshot / Video / Issues) comes up instead of the report sheet. [openReport] and
     * every other entry point keep going straight to the sheet.
     */
    internal fun openShakeChooser() {
        val target = currentActivity() ?: return
        if (target is SnapbugOwnUi) return
        if (FloatingBubbleService.isCapturing()) return
        target.runOnUiThread {
            if (startOverlayService(target)) FloatingBubbleService.openChooser(target)
        }
    }

    /** Whether the host app's Activity is currently resumed (i.e. its window can be captured). */
    internal fun isHostForeground(): Boolean = hostForeground.get()
    internal fun currentAppContext(): Context? = appContextRef.get()
    internal fun shakeController(): ShakeController = shake

    /**
     * Whether a shake will raise the bubble: shake is allowed by the config, the user's toggle
     * is on, and there is an accelerometer. `Snapbug.start()` uses it to decide whether to show
     * the bubble right away. Before [init] it is `false`.
     */
    fun canShakeRaiseOverlay(): Boolean = shake.canRaiseOverlay()

    /**
     * Raises the overlay and opens the report right away (screenshot → sheet). Shared by the
     * home-screen shortcut, notification buttons and shake.
     *
     * Deliberately does not ask for "draw over other apps": the service and the sheet work
     * without it (only the bubble is not drawn), and asking here would block the report behind
     * the permission screen on every shake.
     */
    internal fun raiseOverlayAndOpenReport(activity: Activity) {
        if (startOverlayService(activity)) {
            FloatingBubbleService.openReport(activity)
        }
    }

    /** Starts the overlay service: the notification with its actions, recording, and — when it
     *  is shown at rest ([alwaysShowBubble], or shake cannot open the report) — the floating bubble.
     *
     *  An explicit request: it also clears a previous "closed by the user" state, so the
     *  overlay comes back even if the user dismissed it earlier in this process. Hosts that
     *  start the overlay automatically on every launch should use
     *  [startOverlayUnlessDismissed] instead.
     *
     *  The service starts even without SYSTEM_ALERT_WINDOW — shake, the notification and the
     *  shortcut keep working; only the bubble waits for the permission, which this call asks for
     *  when the bubble should be on screen.
     *
     *  @return true if the service was started (feedback enabled); false if feedback is disabled. */
    fun startOverlay(activity: Activity): Boolean = startOverlay(activity, askPermission = true)

    private fun startOverlay(activity: Activity, askPermission: Boolean): Boolean {
        if (!startOverlayService(activity)) return false
        if (askPermission) askOverlayPermissionIfBubbleNeedsIt(activity)
        return true
    }

    /** Starts the overlay service, which does not need "draw over other apps". */
    private fun startOverlayService(activity: Activity): Boolean {
        if (!currentConfig().enabled) return false
        overlayClosedByUser.set(false)
        FloatingBubbleService.start(activity)
        return true
    }

    /**
     * If the bubble must be on screen at rest ([overlayPermissionNeededAtStart]) but cannot be
     * drawn, opens the permission screen; on return the host resumes and the service draws it.
     */
    private fun askOverlayPermissionIfBubbleNeedsIt(activity: Activity) {
        val needed = overlayPermissionNeededAtStart(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay())
        if (!needed || OverlayPermissionHelper.canDrawOverlays(activity)) return
        overlayPermissionAsked.set(true)
        overlayPending.set(true)
        registerLifecycleCallbackIfNeeded(activity)
        OverlayPermissionHelper.requestOverlayPermission(activity)
    }

    /**
     * The shake toggle changed in the sheet. With shake off the bubble becomes permanent
     * ([bubbleShownWhenIdle]), so ask for "draw over other apps" now if it is missing.
     */
    internal fun onShakeToggleChanged(activity: Activity) {
        if (!currentConfig().enabled) return
        askOverlayPermissionIfBubbleNeedsIt(activity)
    }

    /**
     * Starts the overlay unless the user has closed it in this process.
     *
     * For the automatic start on launch (`Snapbug.start()` from `Activity.onCreate`), which
     * repeats on every Activity recreation, rotation included; plain [startOverlay] would bring
     * a closed bubble back on every rotation. The overlay stays closed until an explicit way
     * back: a shake, the home-screen shortcut, or the host calling [startOverlay].
     *
     * @return what [startOverlay] returns, or false when skipped because of the user's close.
     */
    fun startOverlayUnlessDismissed(activity: Activity): Boolean {
        if (overlayClosedByUser.get()) return false
        if (activity is SnapbugOwnUi) return false
        // Ask for the permission once per process: this path repeats on every onCreate.
        return startOverlay(activity, askPermission = !overlayPermissionAsked.get())
    }

    internal enum class EntryAction { REPORT, RECORD }

    private class PendingEntry(val action: EntryAction, val createdAtMs: Long)

    /**
     * App-icon shortcut and notification buttons: bring the host screen forward and, once it
     * resumes, capture it → sheet ([EntryAction.REPORT]) or start recording ([EntryAction.RECORD]).
     * Screens must be opened from the [entry] trampoline: Android 12+ blocks a service started by
     * a notification from opening them without "draw over other apps". On a cold process the
     * app's main screen is launched and the action waits for it.
     */
    internal fun openFromEntryPoint(entry: Activity, action: EntryAction) {
        // Like a launcher: the main-screen intent with NEW_TASK brings the host's live task
        // forward as is and launches a cold process. REORDER_TO_FRONT on the host screen from
        // another task created a second instance on Android 10.
        // No `package`: the launcher does not set it, and the task's root intent is compared in
        // full (filterEquals), so with a package the system creates a second instance.
        val launch = entry.packageManager.getLaunchIntentForPackage(entry.packageName)
            ?.setPackage(null)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val host = hostActivityRef.get()?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
        val intent = launch
            ?: host?.let { Intent(entry, it.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return
        pendingEntry.set(PendingEntry(action, SystemClock.elapsedRealtime()))
        runCatching { entry.startActivity(intent) }.onFailure { pendingEntry.set(null) }
    }

    /**
     * "Record" from the notification needs no "draw over other apps": "Stop" lives in the
     * notification too, as a screen ([RecorderActivity.stopIntent]) the system opens on tap even
     * with the app in the background.
     */
    private fun runEntry(host: Activity, action: EntryAction) {
        if (host.isFinishing || host.isDestroyed) return
        when (action) {
            EntryAction.REPORT -> raiseOverlayAndOpenReport(host)
            EntryAction.RECORD -> if (startOverlayService(host)) FloatingBubbleService.startRecording(host)
        }
    }

    internal fun showVideoSheetOnNextResume() {
        videoSheetPending.set(true)
    }

    internal fun onOverlayClosedByUser() {
        overlayClosedByUser.set(true)
    }

    private fun registerLifecycleCallbackIfNeeded(activity: Activity) {
        if (lifecycleCallbackRegistered) return
        lifecycleCallbackRegistered = true
        activity.application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(act: Activity) {
                    activityRef.set(WeakReference(act))
                    if (act !is SnapbugOwnUi) hostActivityRef.set(WeakReference(act))
                    hostForeground.set(true)
                    if (act !is SnapbugOwnUi) {
                        if (videoSheetPending.getAndSet(false)) {
                            runCatching { act.startActivity(RecorderActivity.stopIntent(act)) }
                        } else {
                            pendingEntry.getAndSet(null)
                                // A stale press is no longer the same gesture.
                                ?.takeIf { pendingEntryFresh(it.createdAtMs, SystemClock.elapsedRealtime()) }
                                ?.let { entry ->
                                    // Wait for the host's first frame before capturing.
                                    act.window.decorView.postDelayed({ runEntry(act, entry.action) }, ENTRY_SETTLE_MS)
                                }
                        }
                    }
                    if (overlayPending.get() && OverlayPermissionHelper.canDrawOverlays(act)) {
                        overlayPending.set(false)
                        FloatingBubbleService.start(act)
                    }
                    shake.onHostForeground()
                }

                override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
                override fun onActivityStarted(a: Activity) = Unit

                // Cleared only for the Activity we currently believe is on screen:
                // during A → B navigation B resumes before A pauses, and an
                // unconditional clear here would mark a foreground app as background.
                override fun onActivityPaused(a: Activity) {
                    if (activityRef.get()?.get() === a) {
                        hostForeground.set(false)
                        // Recreation (rotation, resize) is not going to the background.
                        // Stopping the monitor would reset the accumulated peaks, and rotation
                        // is a normal side effect of shaking an auto-rotating app.
                        if (!a.isChangingConfigurations) shake.onHostBackground()
                    }
                }

                override fun onActivityStopped(a: Activity) = Unit
                override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
                override fun onActivityDestroyed(a: Activity) = Unit
            },
        )
    }

    /** Stops the floating bubble overlay service if running. */
    fun stopOverlay(context: Context) {
        FloatingBubbleService.stop(context)
    }

    /**
     * Registers a dynamic Home Screen shortcut ("Snapbug") that opens the report sheet on
     * long-press of the app icon. Appended alongside any shortcuts the host app registers.
     * Safe no-op below API 25. Call after [startOverlay].
     */
    fun registerHomeScreenShortcut(activity: Activity) {
        val intent = Intent(activity, SnapbugShortcutActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }
        val shortcut = ShortcutInfoCompat.Builder(activity, "snapbug_open_menu")
            .setShortLabel("Snapbug")
            .setLongLabel(Strings.shortcutLongLabel)
            .setIcon(IconCompat.createWithResource(activity, R.drawable.snapbug_ic_shortcut))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(activity, shortcut)
        shortcutRegistered.set(true)
    }

    /**
     * Whether a home-screen shortcut was actually registered in this process, so the close hint
     * does not promise an icon long-press that does nothing. Not every integration registers one.
     */
    internal fun hasRegisteredHomeScreenShortcut(): Boolean = shortcutRegistered.get()

    /**
     * Renders the floating action button and feedback modal. No-op if the
     * SDK has not been initialised or [DebugFeedbackConfig.enabled] is
     * `false`.
     */
    @Composable
    fun Overlay() {
        DebugFeedbackOverlayImpl()
    }

    /** Delay after the host resumes before an entry-point capture, so the first frame is drawn. */
    private const val ENTRY_SETTLE_MS = 350L
}
