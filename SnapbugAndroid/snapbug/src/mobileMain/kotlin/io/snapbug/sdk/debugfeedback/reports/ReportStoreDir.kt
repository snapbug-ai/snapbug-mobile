package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.files.Path

/**
 * Private package directory: Android `noBackupFilesDir/snapbug/reports` (outside auto-backup),
 * iOS `Application Support/snapbug/reports` (outside iCloud backup).
 */
internal expect fun reportStoreDir(): Path
