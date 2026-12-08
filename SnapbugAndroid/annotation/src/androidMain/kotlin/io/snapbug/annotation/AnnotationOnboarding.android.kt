package io.snapbug.annotation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private const val PREFS_NAME = "snapbug_annotation_onboarding"
private const val KEY_ARROW_HINT_SEEN = "arrow_hint_seen"

@Composable
actual fun rememberAnnotationOnboardingState(): AnnotationOnboardingState {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var seen by remember { mutableStateOf(prefs.getBoolean(KEY_ARROW_HINT_SEEN, false)) }

    return remember(seen) {
        object : AnnotationOnboardingState {
            override val hasSeenArrowHint: Boolean get() = seen
            override fun markArrowHintSeen() {
                prefs.edit().putBoolean(KEY_ARROW_HINT_SEEN, true).apply()
                seen = true
            }
        }
    }
}
