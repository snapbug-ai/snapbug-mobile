package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable

@Composable
expect fun rememberOnboardingCompleted(): OnboardingPrefsState

interface OnboardingPrefsState {
    val isCompleted: Boolean
    fun markCompleted()
    val hasFirstScreenshot: Boolean
    fun markFirstScreenshot()
}
