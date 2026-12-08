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

/**
 * Отмечает первый отчёт вне Compose: на Android отчёты приходят из пузыря через `MainActivity`,
 * а не из галереи на главном экране, и без этой отметки баннер десктопа не показывался бы никогда.
 * Главный экран перечитывает флаг при следующем `setContent`.
 */
fun markFirstScreenshot(context: Context) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_FIRST_SCREENSHOT, true).apply()
}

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
                markFirstScreenshot(context)
                firstScreenshot = true
            }
        }
    }
}
