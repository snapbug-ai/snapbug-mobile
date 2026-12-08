package io.snapbug.sdk.core

import io.snapbug.sdk.SnapbugContext

internal actual fun getAppInfos(snapbugContext: SnapbugContext): AppInfos = AppInfos(
    deviceId = "wasm-device",
    deviceName = "Browser",
    appName = "Snapbug Wasm",
    appPackageName = "io.snapbug.sdk.wasm",
    platform = "wasm"
)
