package io.snapbug.sdk.debugfeedback.issues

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
 * Full-screen Activity that shows locally saved bug reports (issues).
 * Launched from the floating bubble menu via [FloatingBubbleService].
 */
class IssuesActivity : ComponentActivity(), SnapbugOwnUi {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The SDK UI is always dark (graphite) regardless of host app theme or system
        // light/dark mode — pin light (not auto/dark-adaptive) system-bar icons so they
        // stay legible instead of flipping to dark icons on a light-mode phone.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            SnapbugSdkTheme {
                IssuesScreen(onBack = { finish() })
            }
        }
    }

    companion object {
        fun launch(context: Context) {
            // From the report sheet — on top of it, Back returns to it (see startSdkScreen).
            context.startSdkScreen(Intent(context, IssuesActivity::class.java))
        }
    }
}
