package io.snapbug.annotation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSUserDefaults

private const val KEY_ARROW_HINT_SEEN = "snapbug_annotation_arrow_hint_seen"

@Composable
actual fun rememberAnnotationOnboardingState(): AnnotationOnboardingState {
    val defaults = remember { NSUserDefaults.standardUserDefaults }
    var seen by remember { mutableStateOf(defaults.boolForKey(KEY_ARROW_HINT_SEEN)) }

    return remember(seen) {
        object : AnnotationOnboardingState {
            override val hasSeenArrowHint: Boolean get() = seen
            override fun markArrowHintSeen() {
                defaults.setBool(true, KEY_ARROW_HINT_SEEN)
                seen = true
            }
        }
    }
}
