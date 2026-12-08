package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSUserDefaults

private const val KEY_COMPLETED = "recorder_onboarding_completed"
private const val KEY_FIRST_SCREENSHOT = "recorder_first_screenshot_taken"

@Composable
actual fun rememberOnboardingCompleted(): OnboardingPrefsState {
    val defaults = remember { NSUserDefaults.standardUserDefaults }
    var completed by remember { mutableStateOf(defaults.boolForKey(KEY_COMPLETED)) }
    var firstScreenshot by remember { mutableStateOf(defaults.boolForKey(KEY_FIRST_SCREENSHOT)) }

    return remember(completed, firstScreenshot) {
        object : OnboardingPrefsState {
            override val isCompleted: Boolean get() = completed
            override fun markCompleted() {
                defaults.setBool(true, KEY_COMPLETED)
                completed = true
            }
            override val hasFirstScreenshot: Boolean get() = firstScreenshot
            override fun markFirstScreenshot() {
                defaults.setBool(true, KEY_FIRST_SCREENSHOT)
                firstScreenshot = true
            }
        }
    }
}
