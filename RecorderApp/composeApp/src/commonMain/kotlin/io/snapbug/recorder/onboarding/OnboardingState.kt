package io.snapbug.recorder.onboarding

enum class OnboardingStep {
    WELCOME,
    ROLE,
    GOAL,
    PAIN_POINTS,
    SOCIAL_PROOF,
    SOLUTION,
    TINDER_CARDS,
    PROCESSING,
    DEMO,
}

data class OnboardingResponses(
    val role: String? = null,
    val goals: Set<String> = emptySet(),
    val painPoints: Set<String> = emptySet(),
    val tinderAgreed: Set<String> = emptySet(),
)
