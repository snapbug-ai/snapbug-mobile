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

class TaskDetailActivity : ComponentActivity(), SnapbugOwnUi {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The SDK UI is always dark (graphite) regardless of host app theme or system
        // light/dark mode — pin light (not auto/dark-adaptive) system-bar icons so they
        // stay legible instead of flipping to dark icons on a light-mode phone.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val taskId = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
        val focusRun = intent.getBooleanExtra(EXTRA_FOCUS_RUN, false)
        setContent { SnapbugSdkTheme { TaskDetailScreen(taskId = taskId, onBack = { finish() }, focusRun = focusRun) } }
    }
    companion object {
        private const val EXTRA_TASK_ID = "taskId"
        private const val EXTRA_FOCUS_RUN = "focusRun"
        fun launch(context: Context, taskId: String) {
            // Из «Задач» — поверх них (и шторки под ними); NEW_TASK — только без Activity.
            // startSdkScreen вернёт NEW_TASK сам, если Activity под контекстом нет.
            context.startSdkScreen(intent(context, taskId).apply { removeFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }

        /** [focusRun] — из уведомления о решении: экран сразу прокручивается к вопросам/плану/чату прогона. */
        internal fun intent(context: Context, taskId: String, focusRun: Boolean = false): Intent =
            Intent(context, TaskDetailActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_TASK_ID, taskId)
                .putExtra(EXTRA_FOCUS_RUN, focusRun)
    }
}
