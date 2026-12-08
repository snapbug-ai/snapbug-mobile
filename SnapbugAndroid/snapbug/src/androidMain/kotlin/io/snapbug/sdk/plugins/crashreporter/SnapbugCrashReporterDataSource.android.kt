package io.snapbug.sdk.plugins.crashreporter

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal class AndroidCrashFileIo(context: Context) : CrashFileIo {

    private val crashesDir = File(context.filesDir, "snapbug_crashes")

    init {
        crashesDir.mkdirs()
        // A temp file left by a process killed mid-write is garbage, not a crash. Swept once per
        // process, from the first data source, built before the crash handler is installed:
        // sweeping on every list() raced the crashing thread writing its temp file right then,
        // and a later plugin install would race it the same way.
        if (leftoversSwept.compareAndSet(false, true)) {
            crashesDir.listFiles { file -> file.name.endsWith(TEMP_SUFFIX) }?.forEach { it.delete() }
        }
    }

    override fun list(): List<String> = crashesDir.list()?.toList().orEmpty()

    override fun read(name: String): String? = File(crashesDir, name).takeIf { it.exists() }?.readText()

    override fun writeAtomically(name: String, text: String) {
        crashesDir.mkdirs()
        val temp = File(crashesDir, "$name$TEMP_SUFFIX")
        temp.writeText(text)
        if (!temp.renameTo(File(crashesDir, name))) {
            temp.delete()
            error("Could not move crash report into place: $name")
        }
    }

    override fun delete(name: String) {
        File(crashesDir, name).delete()
    }

    private companion object {
        const val TEMP_SUFFIX = ".tmp"
        val leftoversSwept = AtomicBoolean(false)
    }
}

internal actual fun buildSnapbugCrashReporterDataSource(context: SnapbugContext): SnapbugCrashReporterDataSource =
    CrashFileStore(AndroidCrashFileIo(context.context))

internal actual fun crashEnvironment(context: SnapbugContext): CrashEnvironment {
    val appContext = context.context
    val appVersion = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        formatAppVersion(info.versionName, code.toString())
    }.getOrNull()
    val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
    val model = Build.MODEL.orEmpty()
    return CrashEnvironment(
        appVersion = appVersion,
        deviceModel = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim(),
        osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    )
}

/** The Activity in the foreground, recorded as the crash's screen. */
@Volatile
private var resumedScreen: String? = null

internal actual fun setupUncaughtExceptionHandler(
    context: SnapbugContext,
    onCrash: (CrashInfo) -> Unit,
) {
    trackResumedScreen(context.context)

    val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        try {
            onCrash(
                CrashInfo(
                    type = throwable::class.simpleName ?: "Unknown",
                    message = throwable.message ?: "No message",
                    stackTrace = throwable.stackTraceToString(),
                    threadName = thread.name,
                    screen = resumedScreen,
                )
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("Error in crash handler", t)
        } finally {
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}

private fun trackResumedScreen(context: Context) {
    // Snapbug.start runs from Activity.onCreate, so that Activity is already past the callback
    // below: seed it directly.
    if (context is Activity) resumedScreen = context.javaClass.name
    val application = context.applicationContext as? Application ?: return
    application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            resumedScreen = activity.javaClass.name
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}
