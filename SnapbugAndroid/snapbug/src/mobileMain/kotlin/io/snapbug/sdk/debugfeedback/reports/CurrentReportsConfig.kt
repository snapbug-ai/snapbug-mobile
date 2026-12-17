package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig

/**
 * Current SDK configuration for the shared part of draft building (screen, app version).
 * Android: `SnapbugDebugFeedbackSdk`, iOS: `SnapbugDebugFeedbackIos`.
 */
internal expect fun currentReportsConfig(): DebugFeedbackConfig
