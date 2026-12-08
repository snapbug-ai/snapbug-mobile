package io.snapbug.sdk.debugfeedback.reports

import android.os.Build
import io.snapbug.reportpackage.AppInfo
import io.snapbug.sdk.debugfeedback.platform.appContextOrNull

internal actual fun currentAppInfo(): AppInfo? {
    val context = appContextOrNull() ?: return null
    return runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        AppInfo(packageName = context.packageName, versionName = info.versionName, versionCode = code.toString())
    }.getOrNull()
}
