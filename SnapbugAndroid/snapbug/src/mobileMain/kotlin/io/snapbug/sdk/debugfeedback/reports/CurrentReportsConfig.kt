package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig

/**
 * Текущая конфигурация SDK для общей части сборки черновика (экран, версия приложения).
 * Android — `SnapbugDebugFeedbackSdk`, iOS — `SnapbugDebugFeedbackIos`.
 */
internal expect fun currentReportsConfig(): DebugFeedbackConfig
