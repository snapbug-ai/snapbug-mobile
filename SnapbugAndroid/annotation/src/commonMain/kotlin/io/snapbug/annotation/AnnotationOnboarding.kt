package io.snapbug.annotation

import androidx.compose.runtime.Composable

/**
 * Persisted, per-install flag that tracks whether the user has already seen the
 * first-time "draw an arrow" hint on the annotation screen.
 *
 * Mirrors the RecorderApp `OnboardingPrefs` pattern so both consumers (SDK
 * debug-feedback and RecorderApp) get "show once" behaviour without any wiring.
 */
interface AnnotationOnboardingState {
    /** True once the arrow hint has been shown at least once. */
    val hasSeenArrowHint: Boolean

    /** Persist that the arrow hint has been shown. */
    fun markArrowHintSeen()
}

@Composable
expect fun rememberAnnotationOnboardingState(): AnnotationOnboardingState
