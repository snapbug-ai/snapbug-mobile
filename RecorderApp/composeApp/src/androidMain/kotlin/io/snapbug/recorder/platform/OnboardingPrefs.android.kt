package io.snapbug.recorder.platform

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private const val PREFS_NAME = "recorder_onboarding"
private const val KEY_COMPLETED = "onboarding_completed"
private const val KEY_FIRST_SCREENSHOT = "first_screenshot_taken"

@Composable
actual fun rememberOnboardingCompleted(): OnboardingPrefsState {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var completed by remember { mutableStateOf(prefs.getBoolean(KEY_COMPLETED, false)) }
    var firstScreenshot by remember { mutableStateOf(prefs.getBoolean(KEY_FIRST_SCREENSHOT, false)) }

    return remember(completed, firstScreenshot) {
        object : OnboardingPrefsState {
            override val isCompleted: Boolean get() = completed
            override fun markCompleted() {
                prefs.edit().putBoolean(KEY_COMPLETED, true).apply()
                completed = true
            }
            override val hasFirstScreenshot: Boolean get() = firstScreenshot
            override fun markFirstScreenshot() {
                prefs.edit().putBoolean(KEY_FIRST_SCREENSHOT, true).apply()
                firstScreenshot = true
            }
        }
    }
}
