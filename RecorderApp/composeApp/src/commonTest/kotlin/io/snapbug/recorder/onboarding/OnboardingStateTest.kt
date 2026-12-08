package io.snapbug.recorder.onboarding

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingStateTest {

    @Test
    fun stepOrderMatchesFlowSequence() {
        val expected = listOf(
            OnboardingStep.WELCOME,
            OnboardingStep.ROLE,
            OnboardingStep.GOAL,
            OnboardingStep.PAIN_POINTS,
            OnboardingStep.SOCIAL_PROOF,
            OnboardingStep.SOLUTION,
            OnboardingStep.TINDER_CARDS,
            OnboardingStep.PROCESSING,
            OnboardingStep.DEMO,
        )
        assertEquals(expected, OnboardingStep.entries.toList())
    }

    @Test
    fun firstStepIsWelcome() {
        assertEquals(OnboardingStep.WELCOME, OnboardingStep.entries.first())
    }

    @Test
    fun lastStepIsDemo() {
        assertEquals(OnboardingStep.DEMO, OnboardingStep.entries.last())
    }

    // Characterizes the nextStep()/prevStep() bounds logic from OnboardingFlow:
    // advancing past the last step is a no-op, going back from the first is a no-op.
    private fun next(step: OnboardingStep): OnboardingStep {
        val steps = OnboardingStep.entries
        val idx = steps.indexOf(step)
        return if (idx < steps.lastIndex) steps[idx + 1] else step
    }

    private fun prev(step: OnboardingStep): OnboardingStep {
        val steps = OnboardingStep.entries
        val idx = steps.indexOf(step)
        return if (idx > 0) steps[idx - 1] else step
    }

    @Test
    fun nextAdvancesThroughEntireFlow() {
        var step = OnboardingStep.WELCOME
        val visited = mutableListOf(step)
        repeat(OnboardingStep.entries.size) {
            step = next(step)
            visited.add(step)
        }
        // Reaches DEMO and then clamps (last two entries equal).
        assertEquals(OnboardingStep.DEMO, step)
        assertEquals(OnboardingStep.entries.toList(), visited.distinct())
    }

    @Test
    fun nextClampsAtLastStep() {
        assertEquals(OnboardingStep.DEMO, next(OnboardingStep.DEMO))
    }

    @Test
    fun prevClampsAtFirstStep() {
        assertEquals(OnboardingStep.WELCOME, prev(OnboardingStep.WELCOME))
    }

    @Test
    fun nextThenPrevReturnsToSameStep() {
        assertEquals(OnboardingStep.ROLE, prev(next(OnboardingStep.ROLE)))
    }

    @Test
    fun responsesDefaultsAreEmpty() {
        val r = OnboardingResponses()
        assertNull(r.role)
        assertTrue(r.goals.isEmpty())
        assertTrue(r.painPoints.isEmpty())
        assertTrue(r.tinderAgreed.isEmpty())
    }

    @Test
    fun copyUpdatesOnlyTargetedField() {
        val base = OnboardingResponses()
        val withRole = base.copy(role = "QA")
        assertEquals("QA", withRole.role)
        assertTrue(withRole.goals.isEmpty())
        // base remains unchanged (immutability)
        assertNull(base.role)
    }

    @Test
    fun copyAccumulatesSelectionsAcrossSteps() {
        val result = OnboardingResponses()
            .copy(role = "PM")
            .copy(goals = setOf("ship faster", "fewer bugs"))
            .copy(painPoints = setOf("slow repro"))
            .copy(tinderAgreed = setOf("a", "b"))

        assertEquals("PM", result.role)
        assertEquals(setOf("ship faster", "fewer bugs"), result.goals)
        assertEquals(setOf("slow repro"), result.painPoints)
        assertEquals(setOf("a", "b"), result.tinderAgreed)
    }

    @Test
    fun responsesEqualityIsStructural() {
        val a = OnboardingResponses(role = "QA", goals = setOf("x"))
        val b = OnboardingResponses(role = "QA", goals = setOf("x"))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }
}
