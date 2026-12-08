package io.snapbug.annotation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.util.prefs.Preferences

private const val NODE = "io/snapbug/annotation"
private const val KEY_ARROW_HINT_SEEN = "arrow_hint_seen"

@Composable
actual fun rememberAnnotationOnboardingState(): AnnotationOnboardingState {
    val prefs = remember { Preferences.userRoot().node(NODE) }
    var seen by remember { mutableStateOf(prefs.getBoolean(KEY_ARROW_HINT_SEEN, false)) }

    return remember(seen) {
        object : AnnotationOnboardingState {
            override val hasSeenArrowHint: Boolean get() = seen
            override fun markArrowHintSeen() {
                prefs.putBoolean(KEY_ARROW_HINT_SEEN, true)
                seen = true
            }
        }
    }
}
