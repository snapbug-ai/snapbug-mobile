package io.snapbug.sdk.network.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Characterization tests for the deterministic decision logic in [BadQualityConfig].
 * Probabilistic branches are exercised only at their deterministic boundaries
 * (probability 0 -> never, probability 1 -> always).
 */
class BadQualityConfigTest {

    private fun latency(prob: Float, min: Long = 100L, max: Long = 200L) =
        BadQualityConfig.LatencyConfig(
            latencyTriggerProbability = prob,
            minLatencyMs = min,
            maxLatencyMs = max,
        )

    private fun bodyError(weight: Float, code: Int = 500) = BadQualityConfig.Error(
        weight = weight,
        type = BadQualityConfig.Error.Type.Body(
            errorCode = code,
            errorBody = "boom",
            errorContentType = "application/json",
        ),
    )

    private fun config(prob: Double, errors: List<BadQualityConfig.Error>) = BadQualityConfig(
        latency = latency(0f),
        errorProbability = prob,
        errors = errors,
    )

    // --- shouldFail boundaries -------------------------------------------

    @Test
    fun shouldFailIsFalseWhenProbabilityZero() {
        assertFalse(config(0.0, listOf(bodyError(1f))).shouldFail())
    }

    @Test
    fun shouldFailIsFalseWhenProbabilityNegative() {
        assertFalse(config(-1.0, listOf(bodyError(1f))).shouldFail())
    }

    @Test
    fun shouldFailIsAlwaysTrueWhenProbabilityOne() {
        val cfg = config(1.0, listOf(bodyError(1f)))
        // Random.nextDouble() in [0,1) is always < 1.0
        repeat(50) { assertTrue(cfg.shouldFail()) }
    }

    // --- selectRandomError -----------------------------------------------

    @Test
    fun selectRandomErrorReturnsNullWhenNoErrors() {
        assertNull(config(1.0, emptyList()).selectRandomError())
    }

    @Test
    fun selectRandomErrorWithSingleErrorAlwaysReturnsThatError() {
        val only = bodyError(5f)
        val cfg = config(1.0, listOf(only))
        repeat(50) { assertSame(only, cfg.selectRandomError()) }
    }

    @Test
    fun selectRandomErrorAlwaysReturnsOneOfTheConfiguredErrors() {
        val a = bodyError(1f, code = 500)
        val b = bodyError(3f, code = 503)
        val cfg = config(1.0, listOf(a, b))
        repeat(200) {
            val picked = cfg.selectRandomError()
            assertTrue(picked === a || picked === b)
        }
    }

    // --- latency boundaries ----------------------------------------------

    @Test
    fun shouldSimulateLatencyIsFalseAtZeroProbability() {
        assertFalse(latency(0f).shouldSimulateLatency())
    }

    @Test
    fun shouldSimulateLatencyIsTrueAtProbabilityOne() {
        val l = latency(1f)
        repeat(50) { assertTrue(l.shouldSimulateLatency()) }
    }

    @Test
    fun getRandomLatencyStaysWithinInclusiveRange() {
        val l = latency(prob = 1f, min = 100L, max = 200L)
        repeat(200) {
            val v = l.getRandomLatency()
            assertTrue(v in 100L..200L, "latency $v out of range")
        }
    }

    @Test
    fun getRandomLatencyWithEqualBoundsReturnsThatValue() {
        val l = latency(prob = 1f, min = 150L, max = 150L)
        repeat(20) { assertEquals(150L, l.getRandomLatency()) }
    }
}
