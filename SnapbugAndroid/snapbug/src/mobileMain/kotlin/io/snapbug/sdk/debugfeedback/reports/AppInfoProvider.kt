package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.AppInfo

/**
 * The host app as reported by the platform: Android `PackageManager.getPackageInfo`, iOS
 * `NSBundle.mainBundle`. `null` if the platform gave no app identifier (Android:
 * `initFileSystem(context)` not called yet; iOS: the bundle has no `CFBundleIdentifier`).
 */
internal expect fun currentAppInfo(): AppInfo?
