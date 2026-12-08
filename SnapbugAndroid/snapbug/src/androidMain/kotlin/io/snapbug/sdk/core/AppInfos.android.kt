package io.snapbug.sdk.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.utils.AppUtils

private fun deviceId(appContext: Context): String {
    return Settings.Secure.getString(
        appContext.contentResolver,
        Settings.Secure.ANDROID_ID,
    )
}

private fun deviceName(): String {
    return "${Build.MANUFACTURER} ${Build.MODEL}"
}

internal actual fun getAppInfos(snapbugContext: SnapbugContext): AppInfos {
    val appContext = snapbugContext.context

    return AppInfos(
        deviceId = deviceId(appContext),
        deviceName = deviceName(),
        appName = AppUtils.getAppName(appContext),
        appPackageName = AppUtils.getAppPackageName(appContext),
        platform = "android",
    )
}
