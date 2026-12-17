package io.snapbug.recorder.onboarding

enum class OnboardingStep { INTRO, PERMISSIONS, CONNECT }

fun OnboardingStep.next(): OnboardingStep? = OnboardingStep.entries.getOrNull(ordinal + 1)
fun OnboardingStep.previous(): OnboardingStep? = OnboardingStep.entries.getOrNull(ordinal - 1)
