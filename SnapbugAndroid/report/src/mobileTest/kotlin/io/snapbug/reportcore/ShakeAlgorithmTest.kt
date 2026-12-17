package io.snapbug.reportcore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The algorithm is pure math over samples, so threshold calibration is tested here without a
 * device or sensor. Traces are synthetic: each sample is given by hand with its time, so the
 * window, peak gap and mute period are tested deterministically.
 *
 * Thresholds are passed directly (`thresholdG`, `requiredPeaks`): the LOW/MEDIUM/HIGH values of
 * `io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity` are inlined as literals.
 *
 * NOTE on signs: the trace magnitude is SIGNED, and a real shake alternates it as the hand
 * reverses. Holding acceleration in one direction is physically TILT, not shaking, and the
 * low-pass filter correctly absorbs that constant component into the gravity estimate. A trace
 * without sign changes would test tilt and must not fire.
 */
class ShakeAlgorithmTest {

    private val gravity = 9.81
    private val msToNanos = 1_000_000L

    private val mediumThresholdG = 2.2
    private val mediumRequiredPeaks = 3
    private val highThresholdG = 1.6
    private val highRequiredPeaks = 2
    private val lowThresholdG = 2.9
    private val lowRequiredPeaks = 4

    /** See [TABLET_SHAKE_THRESHOLD_SCALE] in ShakeDeviceScale.kt. */
    private val tabletShakeThresholdScale = 0.6

    private fun medium(thresholdScale: Double = 1.0) =
        ShakeAlgorithm(mediumThresholdG, mediumRequiredPeaks, thresholdScale)

    private fun high() = ShakeAlgorithm(highThresholdG, highRequiredPeaks)

    private fun low() = ShakeAlgorithm(lowThresholdG, lowRequiredPeaks)

    /**
     * Runs a trace and returns how many times the algorithm detected a shake. Each element is
     * (offset from start in ms, SIGNED linear acceleration magnitude in g). Acceleration goes on
     * the X axis; constant gravity is added on Z, as a phone lying on its back sees it.
     */
    private fun run(
        algorithm: ShakeAlgorithm,
        trace: List<Pair<Long, Double>>,
    ): Int {
        var fires = 0
        trace.forEach { (atMs, magnitudeG) ->
            val fired = algorithm.feed(
                x = magnitudeG * gravity,
                y = 0.0,
                z = gravity,
                timestampNanos = atMs * msToNanos,
            )
            if (fired) fires++
        }
        return fires
    }

    /** A long rest so the low-pass filter converges on gravity. */
    private fun settle(): List<Pair<Long, Double>> =
        (0..40).map { it * 16L to 0.0 }

    @Test
    fun `three reversals within the window fire once on MEDIUM`() {
        val algorithm = medium()
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
        )
        assertEquals(1, run(algorithm, trace))
    }

    @Test
    fun `walking does not fire`() {
        val algorithm = medium()
        // Walking: ~1.2 g, changing direction every ~250 ms.
        // Always below the 2.2 g threshold, however many steps.
        val trace = settle() + (0 until 20).map { i ->
            (700L + i * 250L) to if (i % 2 == 0) 1.2 else -1.2
        }
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `single hard jolt does not fire`() {
        val algorithm = medium()
        // Phone put down on a desk: one strong peak, nothing after.
        val trace = settle() + listOf(700L to 6.0)
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `peaks spread beyond the window do not accumulate`() {
        val algorithm = medium()
        // Three peaks spread over 3 seconds: never three within the 1000 ms window.
        val trace = settle() + listOf(
            700L to 3.0,
            1900L to -3.0,
            3100L to 3.0,
        )
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `one jolt oversampled counts as a single peak`() {
        val algorithm = medium()
        // One jolt at 60 Hz gives several samples above the threshold in a row, in ONE
        // direction. That is one peak, so it never reaches the required three.
        val trace = settle() + listOf(
            700L to 3.0,
            716L to 3.2,
            732L to 3.1,
            748L to 3.0,
        )
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `debounce suppresses an immediate second shake`() {
        val algorithm = medium()
        // The first three fire at 1000 ms. The second three fall entirely within the
        // 2000 ms mute period, so there must be no second trigger.
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
            1200L to -3.0,
            1400L to 3.0,
            1600L to -3.0,
        )
        assertEquals(1, run(algorithm, trace))
    }

    @Test
    fun `shake after the debounce window fires again`() {
        val algorithm = medium()
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
            // 3100 > 1000 + 2000: the mute period is over.
            3100L to -3.0,
            3250L to 3.0,
            3400L to -3.0,
        )
        assertEquals(2, run(algorithm, trace))
    }

    @Test
    fun `tablet scale lets MEDIUM catch a shake a heavy iPad actually produces`() {
        // Peaks of ~1.5 g without gravity: how an iPad Pro 13 actually shakes (see
        // deviceShakeThresholdScale in debug-feedback's ShakeDeviceScale.kt).
        val trace = settle() + listOf(
            700L to 1.5,
            850L to -1.5,
            1000L to 1.5,
        )
        assertEquals(0, run(medium(), trace))
        assertEquals(1, run(medium(tabletShakeThresholdScale), trace))
    }

    @Test
    fun `HIGH fires on two softer peaks that MEDIUM ignores`() {
        val trace = settle() + listOf(
            700L to 1.9,
            850L to -1.9,
        )
        assertEquals(1, run(high(), trace))
        assertEquals(0, run(medium(), trace))
    }

    @Test
    fun `LOW needs four strong peaks`() {
        // 4.0 g, not 3.2: the filter eats 10% of the FIRST sample after rest, so at 3.2 g the
        // first peak comes out at 2.88 g, just below the LOW threshold of 2.9 g. A test about
        // peak count must not depend on that edge effect.
        val threePeaks = settle() + listOf(
            700L to 4.0,
            850L to -4.0,
            1000L to 4.0,
        )
        assertEquals(0, run(low(), threePeaks))

        val fourPeaks = settle() + listOf(
            700L to 4.0,
            850L to -4.0,
            1000L to 4.0,
            1150L to -4.0,
        )
        assertEquals(1, run(low(), fourPeaks))
    }

    @Test
    fun `reset clears accumulated peaks`() {
        val algorithm = medium()
        run(algorithm, settle() + listOf(700L to 3.0, 850L to -3.0))
        algorithm.reset()
        // Two peaks accumulated before reset; after it, one more peak must not make three.
        val fired = algorithm.feed(
            x = 3.0 * gravity,
            y = 0.0,
            z = gravity,
            timestampNanos = 1000L * msToNanos,
        )
        assertFalse(fired)
    }
}
