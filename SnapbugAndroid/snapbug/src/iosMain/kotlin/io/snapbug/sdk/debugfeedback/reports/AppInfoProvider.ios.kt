package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.AppInfo
import platform.Foundation.NSBundle

internal actual fun currentAppInfo(): AppInfo? {
    val bundle = NSBundle.mainBundle
    val identifier = bundle.bundleIdentifier ?: return null
    return AppInfo(
        packageName = identifier,
        versionName = bundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String,
        versionCode = bundle.objectForInfoDictionaryKey("CFBundleVersion") as? String,
    )
}
