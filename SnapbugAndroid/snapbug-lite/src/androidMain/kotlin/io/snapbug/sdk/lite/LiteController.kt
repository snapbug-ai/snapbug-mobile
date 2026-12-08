package io.snapbug.sdk.lite

import io.snapbug.annotation.ReportSheetTheme
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.io.files.Path
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap

private const val TAG = "SnapbugLite"

/** Normal, install-time permission the HOST app must declare (not `snapbug-lite`'s own
 *  manifest — that stays INTERNET-only) to use `ai.snapbug.SCREENSHOT_PROMPT` on API 34+. */
private const val PERMISSION_DETECT_SCREEN_CAPTURE = "android.permission.DETECT_SCREEN_CAPTURE"

/**
 * Tracks whether the host app is currently in the foreground, counting started-but-not-yet-
 * stopped activities — the same shape `androidx.lifecycle.ProcessLifecycleOwner` uses, kept as
 * a tiny local copy so `snapbug-lite` does not need a new dependency for it. A rotation or an
 * activity-to-activity handoff starts the new activity before stopping the old one, so the
 * count never touches zero in between — only the LAST started activity stopping flips it back.
 *
 * Pure counting logic, deliberately separated from [LiteController] so it is unit-testable
 * without any Android framework class.
 */
internal class ForegroundTracker {
    private var startedCount = 0

    val isForeground: Boolean get() = startedCount > 0

    /** Call from `onActivityStarted`; returns the new foreground state. */
    fun started(): Boolean {
        startedCount++
        return isForeground
    }

    /** Call from `onActivityStopped`; returns the new foreground state. */
    fun stopped(): Boolean {
        startedCount = (startedCount - 1).coerceAtLeast(0)
        return isForeground
    }
}

/**
 * Process-singleton runtime for `snapbug-lite`: shake/`report()` → screenshot → annotate →
 * `.snapbug` package → durable queue → HTTPS upload. One instance for the whole process —
 * [start] is idempotent, and the delivery pipeline ([store]/[queue]/[runtime]) is built once
 * and lives in an app-scoped [scope] for as long as the process does, independent of any one
 * `Activity` (including `LiteReportActivity` itself opening and closing).
 *
 * Connectivity has exactly one signal here, [connected]: "the host app is currently in the
 * foreground" (see [ForegroundTracker]). There is no `ACCESS_NETWORK_STATE` permission in this
 * release-only manifest (by design — see `constraints.md`/`AGENTS.md`), so actual reachability
 * is simply discovered by trying: [io.snapbug.reportcore.ReportQueue.launchIn] flushes once on
 * every `false→true` transition of [connected] (foreground), and
 * [io.snapbug.reportcore.ReportQueue.onReportAdded] flushes immediately when a new report is
 * submitted while already in the foreground. A transient [io.snapbug.reportcore.DeliveryOutcome.Failed]
 * (including "no network") therefore retries on the NEXT foreground transition (background
 * then foreground again) and on the next `submit()` call made while foreground — both already
 * covered without any extra polling or timer.
 */
internal object LiteController {

    @Volatile private var started = false
    private lateinit var config: LiteConfig
    private lateinit var store: ReportStore
    private lateinit var queue: ReportQueue
    private lateinit var runtime: LiteRuntime

    /** Catches any exception that otherwise escapes a child of [scope] uncaught (e.g. from
     *  [android.app.Application.ActivityLifecycleCallbacks] launches) — without this, an
     *  uncaught exception here (disk full, corrupt state file, …) would propagate past
     *  [SupervisorJob] and crash the HOST app, which never asked for any of this. [startInternal]
     *  additionally wraps [ReportStore.open] itself in try/catch (see [storeOpenFailed]) so a
     *  failure there is handled, not merely logged after already escaping. */
    private val exceptionHandler = CoroutineExceptionHandler { _, e ->
        Log.w(TAG, "snapbug-lite: uncaught exception in its app-scoped coroutine", e)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val connected = MutableStateFlow(false)
    private val foregroundTracker = ForegroundTracker()
    private val shake = LiteShake(onShake = { onShake() })

    /** Completed once, by [startInternal]'s coroutine, with whether [ReportStore.open] actually
     *  succeeded. `report()`/`sendReport` await this (see [awaitUsableRuntime]/
     *  [awaitUsableStoreDir]) instead of racing it — a send right after
     *  [ensureStartedForProcessDeath] (which returns before `open()` has necessarily finished)
     *  must not fail with a generic "store is not available" error just because it ran first. */
    private val storeOpened = CompletableDeferred<Boolean>()

    /** `true` once [ReportStore.open] has failed — from then on `snapbug-lite` is permanently
     *  inert for this process: [report] logs and no-ops, same as "not started" (see
     *  [isUsable]). There is no retry: a failed `open()` almost always means a broken
     *  filesystem (disk full, permissions) that will not fix itself mid-process. */
    @Volatile private var storeOpenFailed = false

    /** Whether the delivery pipeline is actually usable right now — [started] alone is not
     *  enough: it is set as soon as the config/store/queue/runtime objects exist, before
     *  [ReportStore.open] (async, in [startInternal]'s coroutine) has even run once. */
    private fun isUsable(): Boolean = started && !storeOpenFailed

    /** Weak: a resumed `Activity` must never be kept alive by this singleton. `null` once the
     *  activity it points to has paused and nothing has resumed yet (app backgrounded, or mid
     *  transition) — [report] treats that the same as "resumed activity is `LiteReportActivity`":
     *  nothing to screenshot. */
    @Volatile private var resumedActivity: WeakReference<Activity>? = null

    /** Only populated on API 34+, and only while [LiteConfig.screenshotPrompt] is on — see
     *  [registerScreenCapturePrompt]. */
    private val screenCaptureCallbacks = WeakHashMap<Activity, Any>()

    /** Logs the missing-permission warning (see [shouldRegisterScreenCapturePrompt]) once per
     *  process rather than on every single `onActivityResumed`. */
    @Volatile private var warnedMissingScreenCapturePermission = false

    /** Logs the non-`https://` `ai.snapbug.SERVER` warning (see [LiteConfig.isInsecureServerUrl])
     *  once per process, in [startInternal]. */
    @Volatile private var warnedInsecureServer = false

    // --- Shake debounce — pure, test-seamed state -------------------------------------------

    private var clock: () -> Long = { System.currentTimeMillis() }
    private var reportAction: () -> Unit = { report() }
    private var lastReportMs: Long? = null
    private const val DEBOUNCE_MS = 2_000L

    /** Test-only seam: lets `LiteControllerTest` drive [onShake]'s debounce with a fake clock
     *  and without triggering the real screenshot → activity flow. Resets the debounce window
     *  so tests do not leak state into one another. */
    internal fun configureForTest(clock: () -> Long, reportAction: () -> Unit) {
        this.clock = clock
        this.reportAction = reportAction
        this.lastReportMs = null
    }

    /** Pure: whether [config] has everything [start] needs to actually run. The only thing that
     *  can be missing is the ingest key — `serverUrl` always has a default (see [LiteConfig]). */
    internal fun shouldStart(config: LiteConfig): Boolean = config.ingestKey != null

    /**
     * Pure: whether an activity whose [Lifecycle.State] is [currentState] (`null` if it is not
     * a [LifecycleOwner]) should be treated as "already resumed" for seeding purposes.
     *
     * Prefers the real lifecycle state over [hasWindowFocus] — `start()` can be called from
     * `onResume` while a dialog (or any other window) temporarily has window focus, in which
     * case [hasWindowFocus] alone would wrongly report "not resumed" and seeding would skip the
     * one `started()` call this activity's eventual single real `onActivityStopped` expects to
     * balance (see [startInternal]'s seeding comment).
     */
    internal fun isEffectivelyResumed(currentState: Lifecycle.State?, hasWindowFocus: Boolean): Boolean =
        currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: hasWindowFocus

    private fun isEffectivelyResumed(activity: Activity): Boolean =
        isEffectivelyResumed((activity as? LifecycleOwner)?.lifecycle?.currentState, activity.hasWindowFocus())

    internal fun onShake() {
        val now = clock()
        val last = lastReportMs
        if (last != null && now - last < DEBOUNCE_MS) return
        lastReportMs = now
        reportAction()
    }

    // --- Public API ---------------------------------------------------------------------------

    /** Idempotent: a second call (even from a different `Activity`) is a no-op — one
     *  `Application`-wide `ActivityLifecycleCallbacks` registration already tracks every
     *  activity in the process, not just the one passed to [start]. */
    fun start(activity: Activity) {
        startInternal(activity.application, seedActivity = activity)
    }

    /** Set in code (`debugFeedback { sheetTheme = … }`, SNA-272); wins over the `<meta-data>`. */
    @Volatile var codeSheetTheme: ReportSheetTheme? = null

    /** The report sheet's colors: [codeSheetTheme], else `<meta-data>` ([LiteConfig.sheetTheme]), else graphite. */
    fun sheetTheme(): ReportSheetTheme =
        codeSheetTheme ?: (if (::config.isInitialized) config.sheetTheme else null) ?: ReportSheetTheme.Dark

    /** Captures the currently-resumed activity's window, writes it to a temporary PNG, and
     *  opens [LiteReportActivity] on it. A no-op (logged, not thrown) when there is nothing
     *  reportable resumed: either nothing is resumed (app backgrounded) or the resumed activity
     *  IS [LiteReportActivity] — reporting the report screen itself makes no sense. */
    fun report() {
        if (!isUsable()) {
            Log.w(TAG, "Snapbug.report() ignored: snapbug-lite is not started (or its report store failed to open)")
            return
        }
        val activity = resumedActivity?.get()
        if (activity == null || activity is LiteReportActivity) {
            Log.i(TAG, "Snapbug.report() ignored: no reportable activity is currently resumed")
            return
        }
        val screenName = activity.javaClass.simpleName
        val appContext = activity.applicationContext
        scope.launch {
            val bitmap = LiteScreenshot.capture(activity)
            if (bitmap == null) {
                Log.w(TAG, "Snapbug.report(): screenshot capture failed")
                return@launch
            }
            val reportId = UUID.randomUUID().toString()
            val file = try {
                writeScreenshotPng(appContext, reportId, bitmap)
            } finally {
                bitmap.recycle()
            }
            if (file == null) {
                Log.w(TAG, "Snapbug.report(): failed to write the screenshot to cache")
                return@launch
            }
            withContext(Dispatchers.Main) {
                LiteReportActivity.launch(appContext, reportId, file.absolutePath, screenName)
            }
        }
    }

    // --- Used by LiteReportActivity ------------------------------------------------------------

    /**
     * `LiteReportActivity` can be recreated by the system in a fresh process (task resumed from
     * recents after the app was killed) where nothing has called [start] yet — there is no
     * `Activity` available to call [start] with at that point, only the recreated activity's
     * `applicationContext`. This starts the pipeline from that context's `<application>`
     * meta-data if possible; returns `false` (caller must `finish()`, not crash) if there is no
     * valid ingest key, or [Context.getApplicationContext] is for some reason not an
     * [Application].
     */
    internal fun ensureStartedForProcessDeath(context: Context): Boolean {
        if (started) return true
        val application = context.applicationContext as? Application ?: return false
        return startInternal(application, seedActivity = null)
    }

    internal fun runtimeOrNull(): LiteRuntime? = if (isUsable()) runtime else null

    internal fun storeDirOrNull(): Path? = if (isUsable()) store.dir else null

    /**
     * Suspends until [ReportStore.open] has actually finished (succeeded or failed) before
     * deciding, instead of only checking the synchronous [started] flag like [runtimeOrNull].
     * [LiteReportActivity.sendReport] uses this: [ensureStartedForProcessDeath] can return
     * before `open()` has necessarily completed, and a send landing in that window must wait
     * for the real outcome rather than fail with a generic "store is not available" error.
     */
    internal suspend fun awaitUsableRuntime(): LiteRuntime? {
        if (!started) return null
        storeOpened.await()
        return runtimeOrNull()
    }

    /** [awaitUsableRuntime]'s counterpart for the store's package directory. */
    internal suspend fun awaitUsableStoreDir(): Path? {
        if (!started) return null
        storeOpened.await()
        return storeDirOrNull()
    }

    /**
     * Runs [block] in the controller's own app-scoped, `Dispatchers.IO` [scope] — NOT the
     * caller's composition/lifecycle scope. [LiteReportActivity]'s Send handler uses this so
     * that leaving the report screen (back press, `onDismiss`, the activity finishing for any
     * reason) cannot cancel an in-flight package write/upload halfway through; a
     * `rememberCoroutineScope()` in that activity would be cancelled the moment its composition
     * leaves. Returns `null` (does nothing) if `snapbug-lite` is not started — there is no
     * `queue`/`runtime` to submit to.
     */
    internal fun launchInProcessScope(block: suspend CoroutineScope.() -> Unit): Job? {
        if (!started) return null
        return scope.launch(block = block)
    }

    // --- Internals ------------------------------------------------------------------------------

    @Synchronized
    private fun startInternal(application: Application, seedActivity: Activity?): Boolean {
        if (started) return true
        val cfg = LiteConfig.from(readMetaData(application))
        if (!shouldStart(cfg)) {
            Log.w(TAG, "snapbug-lite not started: missing/invalid ai.snapbug.KEY <meta-data>")
            return false
        }
        config = cfg
        if (LiteConfig.isInsecureServerUrl(cfg.serverUrl) && !warnedInsecureServer) {
            warnedInsecureServer = true
            Log.w(
                TAG,
                "ai.snapbug.SERVER (${cfg.serverUrl}) is not https:// — keeping it as configured " +
                    "(the ingest key is public, and local dev legitimately uses http://10.0.2.2:8090 " +
                    "or http://localhost:8090), but double check this is intentional in production",
            )
        }
        val dir = Path(File(application.noBackupFilesDir, "snapbug-lite/reports").absolutePath)
        // Decision: capped at LiteRuntime.DEFAULT_CAP_BYTES (20 MB), not ReportStore's own
        // 500 MB default — a release build has no report list UI justifying that much history.
        val newStore = ReportStore(dir, maxBytes = LiteRuntime.DEFAULT_CAP_BYTES)
        val transport = HttpsPackageTransport(cfg.serverUrl, cfg.ingestKey!!)
        val newQueue = ReportQueue(newStore, transport, log = { message, throwable -> Log.w(TAG, message, throwable) })
        val newRuntime = LiteRuntime(newStore, newQueue, scope, log = { Log.w(TAG, it) })
        store = newStore
        queue = newQueue
        runtime = newRuntime
        scope.launch {
            try {
                newStore.open()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Disk full, permissions, a corrupt state file, … — never let this escape and
                // crash the HOST app (see the exceptionHandler KDoc). snapbug-lite becomes
                // permanently inert for this process instead: report() logs and no-ops.
                Log.w(TAG, "snapbug-lite: ReportStore.open failed; snapbug-lite is inert for this process", e)
                storeOpenFailed = true
                storeOpened.complete(false)
                return@launch
            }
            storeOpened.complete(true)
            newRuntime.start(connected)
        }
        application.registerActivityLifecycleCallbacks(lifecycleCallbacks)
        // start()'s Activity may already be resumed (e.g. called later than onCreate, or any
        // call site past onResume) by the time this registration takes effect — the
        // Application-wide callbacks above only fire for FUTURE transitions, so a
        // currently-resumed activity's onStart/onResume are never (re-)delivered.
        // isEffectivelyResumed prefers the real lifecycle state (correct even with another
        // window — e.g. a dialog — temporarily stealing window focus, where hasWindowFocus()
        // would wrongly say "not resumed" and skip seeding); it falls back to hasWindowFocus()
        // only for a plain Activity that is not a LifecycleOwner. Seeding is exactly ONE
        // started() call, correctly balanced by that same activity's eventual single real
        // onActivityStopped — it must NOT be seeded when the activity is merely in onCreate
        // (neither signal is true there), or the later real onActivityStarted would double-count.
        if (seedActivity != null && isEffectivelyResumed(seedActivity)) {
            resumedActivity = WeakReference(seedActivity)
            connected.value = foregroundTracker.started()
        }
        started = true
        return true
    }

    private fun readMetaData(context: Context): Bundle? = try {
        context.packageManager
            .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            .metaData
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** `false` from [Bitmap.compress] means the file is unusable (or absent) — never hand a
     *  partially/un-written PNG to [LiteReportActivity]. */
    private fun writeScreenshotPng(context: Context, reportId: String, bitmap: Bitmap): File? {
        val dir = File(context.cacheDir, "snapbug-lite").apply { mkdirs() }
        val file = File(dir, "$reportId.png")
        return try {
            val ok = FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            if (!ok) {
                Log.w(TAG, "writeScreenshotPng: Bitmap.compress returned false for $reportId")
                file.delete()
                return null
            }
            file
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "writeScreenshotPng failed: ${e.message}")
            file.delete()
            null
        }
    }

    /**
     * Pure: whether [LiteController] should register the API 34+ screenshot-capture callback.
     * `registerScreenCaptureCallback` requires the host app to declare the (normal,
     * install-time) `android.permission.DETECT_SCREEN_CAPTURE` permission — `snapbug-lite`'s own
     * manifest stays INTERNET-only (see `LiteManifestGuardTest`/`AGENTS.md`), so a host that
     * turns on `ai.snapbug.SCREENSHOT_PROMPT` without declaring that permission itself must be
     * degraded gracefully, not crash on every resume (`SecurityException`). See
     * [LiteConfig.screenshotPrompt]'s KDoc.
     */
    internal fun shouldRegisterScreenCapturePrompt(
        screenshotPromptEnabled: Boolean,
        sdkInt: Int,
        hasDetectScreenCapturePermission: Boolean,
    ): Boolean = screenshotPromptEnabled && sdkInt >= 34 && hasDetectScreenCapturePermission

    private fun maybeRegisterScreenCapturePrompt(activity: Activity) {
        if (!config.screenshotPrompt || Build.VERSION.SDK_INT < 34) return
        val hasPermission = activity.checkSelfPermission(PERMISSION_DETECT_SCREEN_CAPTURE) == PERMISSION_GRANTED
        if (!shouldRegisterScreenCapturePrompt(config.screenshotPrompt, Build.VERSION.SDK_INT, hasPermission)) {
            if (!warnedMissingScreenCapturePermission) {
                warnedMissingScreenCapturePermission = true
                Log.w(
                    TAG,
                    "ai.snapbug.SCREENSHOT_PROMPT is enabled but the host app has not declared " +
                        "$PERMISSION_DETECT_SCREEN_CAPTURE in its AndroidManifest.xml — the " +
                        "screenshot prompt is disabled until it is",
                )
            }
            return
        }
        registerScreenCapturePrompt(activity)
    }

    private fun registerScreenCapturePrompt(activity: Activity) {
        if (Build.VERSION.SDK_INT < 34) return
        try {
            val callback = Activity.ScreenCaptureCallback { showScreenshotPromptDialog(activity) }
            activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
            screenCaptureCallbacks[activity] = callback
        } catch (e: SecurityException) {
            // Defensive: the permission check above can race a runtime revoke on some OEM
            // builds (or simply be wrong about a device's enforcement) — never crash for this.
            Log.w(TAG, "registerScreenCaptureCallback denied: ${e.message}")
        }
    }

    private fun unregisterScreenCapturePrompt(activity: Activity) {
        if (Build.VERSION.SDK_INT < 34) return
        val callback = screenCaptureCallbacks.remove(activity) as? Activity.ScreenCaptureCallback ?: return
        try {
            activity.unregisterScreenCaptureCallback(callback)
        } catch (e: SecurityException) {
            Log.w(TAG, "unregisterScreenCaptureCallback denied: ${e.message}")
        }
    }

    private fun showScreenshotPromptDialog(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.snapbug_lite_prompt_title))
            .setPositiveButton(activity.getString(R.string.snapbug_lite_prompt_yes)) { _, _ -> report() }
            .setNegativeButton(activity.getString(R.string.snapbug_lite_prompt_no), null)
            .show()
    }

    private val lifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) {
            connected.value = foregroundTracker.started()
        }

        override fun onActivityResumed(activity: Activity) {
            resumedActivity = WeakReference(activity)
            if (activity !is LiteReportActivity) {
                if (config.shake) shake.start(activity)
                maybeRegisterScreenCapturePrompt(activity)
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (resumedActivity?.get() === activity) resumedActivity = null
            shake.stop()
            unregisterScreenCapturePrompt(activity)
        }

        override fun onActivityStopped(activity: Activity) {
            connected.value = foregroundTracker.stopped()
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
