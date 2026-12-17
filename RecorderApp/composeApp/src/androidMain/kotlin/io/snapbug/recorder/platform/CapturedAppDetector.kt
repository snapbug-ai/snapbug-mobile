package io.snapbug.recorder.platform

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * Which app the bubble captured. Android tells another app this only through usage access, a
 * special permission the user turns on in Settings; without it every answer is `null`.
 */
object CapturedAppDetector {

    private const val LOOKBACK_MS = 60 * 60 * 1000L
    private const val SYSTEM_UI = "com.android.systemui"

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * The app last brought to the screen, or `null` without access or when that is the recorder,
     * the launcher or System UI: the capture is not about a product app then.
     */
    fun foregroundApp(context: Context): String? {
        if (!hasAccess(context)) return null
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = runCatching { usage.queryEvents(now - LOOKBACK_MS, now) }.getOrNull() ?: return null
        val event = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = event.packageName
        }
        return last?.takeUnless { it == context.packageName || it == SYSTEM_UI || it == launcherPackage(context) }
    }

    /** Opens the usage access list, on this app's own switch where the device supports it. */
    fun openSettings(context: Context) {
        val own = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}"))
        val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        for (intent in listOf(own, list)) {
            try {
                // From an activity, Back returns to the recorder; only a bare context needs a new task.
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    private fun launcherPackage(context: Context): String? =
        context.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
}
