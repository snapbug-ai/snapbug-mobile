package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos

internal actual fun currentReportsConfig(): DebugFeedbackConfig = SnapbugDebugFeedbackIos.currentConfig()
