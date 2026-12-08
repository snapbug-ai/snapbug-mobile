package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.AppInfo

/**
 * Приложение-хозяин по данным платформы: Android `PackageManager.getPackageInfo`,
 * iOS `NSBundle.mainBundle`. `null` — платформа не назвала идентификатор приложения
 * (Android: `initFileSystem(context)` ещё не вызван; iOS: у бандла нет `CFBundleIdentifier`).
 */
internal expect fun currentAppInfo(): AppInfo?
