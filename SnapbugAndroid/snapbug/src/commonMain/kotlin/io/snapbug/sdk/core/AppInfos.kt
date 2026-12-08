package io.snapbug.sdk.core

import io.snapbug.sdk.SnapbugContext

internal data class AppInfos(
    val deviceId: String,
    val deviceName: String,
    val appName: String,
    val appPackageName: String,
    val platform: String,
)

internal expect fun getAppInfos(snapbugContext: SnapbugContext) : AppInfos