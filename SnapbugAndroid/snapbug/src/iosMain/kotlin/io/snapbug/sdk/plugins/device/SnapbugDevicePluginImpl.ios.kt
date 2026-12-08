package io.snapbug.sdk.plugins.device

import io.snapbug.sdk.SnapbugContext

internal actual fun restartApp(context: SnapbugContext) {
    // Not supported: iOS gives an app no way to relaunch itself, and exit() would only
    // kill it, leaving the user to reopen it by hand — so this stays a no-op on iOS.
}

internal actual fun getDeviceSerial(): String {
    return platform.UIKit.UIDevice.currentDevice.identifierForVendor?.UUIDString
        ?: platform.UIKit.UIDevice.currentDevice.name
}