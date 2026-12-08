package io.snapbug.recorder.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
fun OnboardingFlow(onComplete: () -> Unit) {
    var currentStep by remember { mutableStateOf(OnboardingStep.WELCOME) }
    var responses by remember { mutableStateOf(OnboardingResponses()) }
    // Track direction for slide animation
    var direction by remember { mutableIntStateOf(1) }

    fun nextStep() {
        direction = 1
        val steps = OnboardingStep.entries
        val idx = steps.indexOf(currentStep)
        if (idx < steps.lastIndex) {
            currentStep = steps[idx + 1]
        }
    }

    fun prevStep() {
        direction = -1
        val steps = OnboardingStep.entries
        val idx = steps.indexOf(currentStep)
        if (idx > 0) {
            currentStep = steps[idx - 1]
        }
    }

    val onBack: (() -> Unit)? = if (currentStep != OnboardingStep.WELCOME) {
        { prevStep() }
    } else null

    AnimatedContent(
        targetState = currentStep,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            (slideInHorizontally { it / 3 * direction } + fadeIn()) togetherWith
                (slideOutHorizontally { -it / 3 * direction } + fadeOut())
        },
    ) { step ->
        when (step) {
            OnboardingStep.WELCOME -> WelcomeScreen(
                onStart = { nextStep() },
            )

            OnboardingStep.ROLE -> RoleScreen(
                onNext = { role ->
                    responses = responses.copy(role = role)
                    nextStep()
                },
                onBack = { prevStep() },
            )

            OnboardingStep.GOAL -> GoalScreen(
                onNext = { goals ->
                    responses = responses.copy(goals = goals)
                    nextStep()
                },
                onBack = { prevStep() },
            )

            OnboardingStep.PAIN_POINTS -> PainPointsScreen(
                onNext = { pains ->
                    responses = responses.copy(painPoints = pains)
                    nextStep()
                },
                onBack = { prevStep() },
            )

            OnboardingStep.SOCIAL_PROOF -> SocialProofScreen(
                onNext = { nextStep() },
                onBack = { prevStep() },
            )

            OnboardingStep.SOLUTION -> SolutionScreen(
                onNext = { nextStep() },
                onBack = { prevStep() },
            )

            OnboardingStep.TINDER_CARDS -> TinderCardsScreen(
                onComplete = { agreed ->
                    responses = responses.copy(tinderAgreed = agreed)
                    nextStep()
                },
                onBack = { prevStep() },
            )

            OnboardingStep.PROCESSING -> ProcessingScreen(
                onComplete = { nextStep() },
            )

            // Last step: straight into the app — the Recorder is free, with no sign-up gate.
            OnboardingStep.DEMO -> DemoScreen(
                onComplete = onComplete,
                onBack = { prevStep() },
            )
        }
    }
}
