package io.snapbug.sdk.debugfeedback.internal.askai

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.snapbug.sdk.debugfeedback.internal.startSdkScreen
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme

/**
 * Full-screen Activity that hosts the Ask AI chat screen.
 * Launched from the floating bubble menu, or from the annotation screen with an
 * attached (annotated) screenshot.
 */
internal class AskAiActivity : ComponentActivity(), SnapbugOwnUi {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The SDK UI is always dark (graphite) regardless of host app theme or system
        // light/dark mode — pin light (not auto/dark-adaptive) system-bar icons so they
        // stay legible instead of flipping to dark icons on a light-mode phone.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        val screenshotPath = intent.getStringExtra(EXTRA_SCREENSHOT_PATH)

        setContent {
            SnapbugSdkTheme {
                AskAiScreen(
                    onBack = { finish() },
                    initialScreenshotPath = screenshotPath,
                )
            }
        }
    }

    companion object {
        private const val EXTRA_SCREENSHOT_PATH = "ask_screenshot_path"

        fun launch(context: Context, screenshotPath: String? = null) {
            val intent = Intent(context, AskAiActivity::class.java).apply {
                if (screenshotPath != null) putExtra(EXTRA_SCREENSHOT_PATH, screenshotPath)
            }
            // From the sheet/editor: on top of them, Back returns to them (see startSdkScreen).
            context.startSdkScreen(intent)
        }
    }
}
