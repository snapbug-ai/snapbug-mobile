package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.files.Path

/**
 * Приватный каталог пакетов: Android `noBackupFilesDir/snapbug/reports` (вне auto-backup),
 * iOS `Application Support/snapbug/reports` (вне iCloud-бэкапа).
 */
internal expect fun reportStoreDir(): Path
