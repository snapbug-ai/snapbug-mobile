package io.snapbug.sdk.debugfeedback

import android.app.Activity
import androidx.compose.runtime.Composable
import io.snapbug.annotation.ReportSheetTheme

object SnapbugDebugFeedbackSdk {

    var alwaysShowBubble: Boolean = false

    var sheetTheme: ReportSheetTheme? = null

    @Suppress("UNUSED_PARAMETER")
    fun init(activity: Activity, config: DebugFeedbackConfig = DebugFeedbackConfig()) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun updateConfig(config: DebugFeedbackConfig) = Unit

    @Composable
    fun Overlay() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun startOverlay(activity: Activity): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun startOverlayUnlessDismissed(activity: Activity): Boolean = false
    fun canShakeRaiseOverlay(): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun registerHomeScreenShortcut(activity: Activity) = Unit

    fun openReport() = Unit
}
