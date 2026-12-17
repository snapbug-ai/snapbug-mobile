package io.snapbug.recorder.onboarding

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OnboardingStateTest {
    @Test
    fun threeStepsInOrder() {
        assertEquals(
            listOf(OnboardingStep.INTRO, OnboardingStep.PERMISSIONS, OnboardingStep.CONNECT),
            OnboardingStep.entries.toList(),
        )
    }

    @Test
    fun nextWalksForwardAndEndsWithNull() {
        assertEquals(OnboardingStep.PERMISSIONS, OnboardingStep.INTRO.next())
        assertEquals(OnboardingStep.CONNECT, OnboardingStep.PERMISSIONS.next())
        assertNull(OnboardingStep.CONNECT.next())
    }

    @Test
    fun previousWalksBackAndStartsWithNull() {
        assertNull(OnboardingStep.INTRO.previous())
        assertEquals(OnboardingStep.INTRO, OnboardingStep.PERMISSIONS.previous())
        assertEquals(OnboardingStep.PERMISSIONS, OnboardingStep.CONNECT.previous())
    }
}
