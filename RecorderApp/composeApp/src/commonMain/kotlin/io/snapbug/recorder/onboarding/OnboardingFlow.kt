package io.snapbug.recorder.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.platform.rememberCaptureLauncher
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OnboardingFlow(
    connectionState: DesktopConnectionState,
    onConnect: (ConnectionInfo) -> Unit,
    onDisconnect: () -> Unit,
    onComplete: () -> Unit,
) {
    var step by remember { mutableStateOf(OnboardingStep.INTRO) }
    val launcher = rememberCaptureLauncher()
    fun forward() { step.next()?.let { step = it } ?: onComplete() }
    fun back() { step.previous()?.let { step = it } }
    // System Back walks the steps; on the first step it leaves the app as usual.
    BackHandler(enabled = step.previous() != null) { back() }
    AnimatedContent(
        targetState = step,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { fadeIn() togetherWith fadeOut() },
    ) { s ->
        when (s) {
            OnboardingStep.INTRO -> IntroStep(onNext = ::forward)
            OnboardingStep.PERMISSIONS -> PermissionsStep(launcher, onNext = ::forward, onBack = ::back)
            OnboardingStep.CONNECT -> ConnectStep(connectionState, onConnect, onDisconnect, onDone = ::forward, onBack = ::back)
        }
    }
}
