package io.snapbug.recorder.platform

import android.content.pm.ApplicationInfo

actual val isDebugBuild: Boolean =
    try {
        val appInfo = Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null)
            ?.let { it as? android.app.Application }
            ?.applicationInfo
        appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    } catch (_: Exception) {
        false
    }
