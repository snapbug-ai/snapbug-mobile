package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

internal actual fun currentReportsConfig(): DebugFeedbackConfig = SnapbugDebugFeedbackSdk.currentConfig()
