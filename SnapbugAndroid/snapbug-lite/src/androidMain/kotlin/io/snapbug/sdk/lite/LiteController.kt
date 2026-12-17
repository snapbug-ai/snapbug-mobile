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

/** Install-time permission the host app must declare itself (`snapbug-lite`'s manifest stays
 *  INTERNET-only) to use `ai.snapbug.SCREENSHOT_PROMPT` on API 34+. */
private const val PERMISSION_DETECT_SCREEN_CAPTURE = "android.permission.DETECT_SCREEN_CAPTURE"

/**
 * Tracks whether the host app is in the foreground by counting started-but-not-stopped
 * activities, like `ProcessLifecycleOwner` but without the extra dependency. Rotations and
 * activity handoffs start the new activity before stopping the old one, so the count never
 * hits zero in between.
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
 * `.snapbug` package → durable queue → HTTPS upload. [start] is idempotent; the delivery
 * pipeline lives in an app-scoped [scope], independent of any `Activity`.
 *
 * The only connectivity signal is [connected] = "app is in the foreground". The manifest has
 * no `ACCESS_NETWORK_STATE` by design, so reachability is discovered by trying: the queue
 * flushes on every background→foreground transition and on each submit while in the
 * foreground. A failed delivery (including "no network") retries on the next of either.
 */
internal object LiteController {

    @Volatile private var started = false
    private lateinit var config: LiteConfig
    private lateinit var store: ReportStore
    private lateinit var queue: ReportQueue
    private lateinit var runtime: LiteRuntime

    /** Without this, an uncaught exception in [scope] (disk full, corrupt state file, …) would
     *  propagate past [SupervisorJob] and crash the host app. */
    private val exceptionHandler = CoroutineExceptionHandler { _, e ->
        Log.w(TAG, "snapbug-lite: uncaught exception in its app-scoped coroutine", e)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val connected = MutableStateFlow(false)
    private val foregroundTracker = ForegroundTracker()
    private val shake = LiteShake(onShake = { onShake() })

    /** Completed with whether [ReportStore.open] succeeded. Senders await it instead of racing
     *  it: [ensureStartedForProcessDeath] returns before `open()` has finished. */
    private val storeOpened = CompletableDeferred<Boolean>()

    /** Once [ReportStore.open] fails, `snapbug-lite` stays inert for the process. No retry: a
     *  failed `open()` almost always means a broken filesystem that will not fix itself. */
    @Volatile private var storeOpenFailed = false

    /** [started] alone is not enough: it is set before the async [ReportStore.open] has run. */
    private fun isUsable(): Boolean = started && !storeOpenFailed

    /** Weak so this singleton never leaks an `Activity`; `null` while nothing is resumed. */
    @Volatile private var resumedActivity: WeakReference<Activity>? = null

    private val screenCaptureCallbacks = WeakHashMap<Activity, Any>()

    @Volatile private var warnedMissingScreenCapturePermission = false

    @Volatile private var warnedInsecureServer = false

    private var clock: () -> Long = { System.currentTimeMillis() }
    private var reportAction: () -> Unit = { report() }
    private var lastReportMs: Long? = null
    private const val DEBOUNCE_MS = 2_000L

    /** Test seam for [onShake]'s debounce; also resets the debounce window. */
    internal fun configureForTest(clock: () -> Long, reportAction: () -> Unit) {
        this.clock = clock
        this.reportAction = reportAction
        this.lastReportMs = null
    }

    /** Only the ingest key can be missing; `serverUrl` always has a default. */
    internal fun shouldStart(config: LiteConfig): Boolean = config.ingestKey != null

    /**
     * Whether an activity counts as already resumed for seeding ([currentState] is `null` for a
     * non-[LifecycleOwner]). Prefers the lifecycle state over [hasWindowFocus]: a dialog can
     * hold window focus while the activity is resumed, and a missed seed would unbalance the
     * activity's later `onActivityStopped`.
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

    /** Idempotent: one `Application`-wide callback registration tracks every activity. */
    fun start(activity: Activity) {
        startInternal(activity.application, seedActivity = activity)
    }

    /** Set in code (`debugFeedback { sheetTheme = … }`); wins over the `<meta-data>`. */
    @Volatile var codeSheetTheme: ReportSheetTheme? = null

    /** The report sheet's colors: [codeSheetTheme], else `<meta-data>` ([LiteConfig.sheetTheme]), else graphite. */
    fun sheetTheme(): ReportSheetTheme =
        codeSheetTheme ?: (if (::config.isInitialized) config.sheetTheme else null) ?: ReportSheetTheme.Dark

    /** Screenshots the resumed activity and opens [LiteReportActivity] on it. Logs and no-ops
     *  when nothing reportable is resumed (app backgrounded, or the report screen itself). */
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

    /**
     * `LiteReportActivity` can be recreated in a fresh process (resumed from recents after the
     * app was killed) where [start] was never called. Starts the pipeline from the
     * `<application>` meta-data; returns `false` (caller must `finish()`) if that is impossible.
     */
    internal fun ensureStartedForProcessDeath(context: Context): Boolean {
        if (started) return true
        val application = context.applicationContext as? Application ?: return false
        return startInternal(application, seedActivity = null)
    }

    internal fun runtimeOrNull(): LiteRuntime? = if (isUsable()) runtime else null

    internal fun storeDirOrNull(): Path? = if (isUsable()) store.dir else null

    /** Like [runtimeOrNull], but first waits for [ReportStore.open] to finish. */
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
     * Runs [block] in the app-scoped [scope], not the caller's composition scope, so leaving
     * the report screen cannot cancel a package write/upload halfway. Returns `null` if not
     * started.
     */
    internal fun launchInProcessScope(block: suspend CoroutineScope.() -> Unit): Job? {
        if (!started) return null
        return scope.launch(block = block)
    }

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
        // Capped well below ReportStore's 500 MB default: a release build has no report list UI
        // that would justify that much history.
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
                // Never crash the host app; snapbug-lite becomes inert for this process instead.
                Log.w(TAG, "snapbug-lite: ReportStore.open failed; snapbug-lite is inert for this process", e)
                storeOpenFailed = true
                storeOpened.complete(false)
                return@launch
            }
            storeOpened.complete(true)
            newRuntime.start(connected)
        }
        application.registerActivityLifecycleCallbacks(lifecycleCallbacks)
        // The callbacks only fire for future transitions, so an activity that is already
        // resumed is seeded with exactly one started() call, balanced by its later
        // onActivityStopped. Not seeded from onCreate: the real onActivityStarted would then
        // double-count.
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

    /** Returns `null` rather than a partially written PNG. */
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
     * `registerScreenCaptureCallback` (API 34+) requires the host app to declare
     * `DETECT_SCREEN_CAPTURE`; `snapbug-lite`'s manifest stays INTERNET-only. Without the
     * permission the prompt is skipped instead of throwing `SecurityException` on every resume.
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
            // The permission check can be wrong on some OEM builds; never crash for this.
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
