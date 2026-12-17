package io.snapbug.reportcore

import kotlin.math.sqrt

/**
 * Shake detector over a stream of accelerometer samples. Pure math with no platform
 * dependencies, so threshold calibration is unit-tested without a device.
 *
 * How it works:
 * 1. A low-pass filter estimates gravity; subtracting it gives linear acceleration.
 * 2. The linear acceleration magnitude is converted to g.
 * 3. A peak is a magnitude above the threshold at least [MIN_PEAK_GAP_MS] after the previous
 *    peak: one jolt at 60 Hz yields several samples above the threshold in a row, and they must
 *    not count as several peaks.
 * 4. A shake is `requiredPeaks` peaks within the sliding [WINDOW_MS] window.
 * 5. After a trigger: mute for [DEBOUNCE_MS] and clear the buffer, otherwise the tail of the
 *    same shake would trigger again.
 *
 * A shake must change direction: constant acceleration one way is TILT, and the low-pass filter
 * absorbs it into the gravity estimate by design. That's intended: a phone tilted on a desk is
 * not a bug report.
 *
 * NOT thread-safe. Platform monitors must feed samples from a single thread (Android: the main
 * Looper, not a separate sensor thread; iOS: the main queue).
 *
 * Thresholds (`thresholdG`, `requiredPeaks`) come from the caller; sensitivity-level calibration
 * lives in the host (e.g. `ShakeSensitivity` in debug-feedback).
 */
@InternalSnapbugApi
class ShakeAlgorithm(
    thresholdG: Double,
    private val requiredPeaks: Int,
    /** Per-device threshold multiplier (e.g. tablet vs phone). */
    thresholdScale: Double = 1.0,
) {

    private val thresholdG = thresholdG * thresholdScale

    private var gravityX = 0.0
    private var gravityY = 0.0
    private var gravityZ = 0.0
    private var gravityInitialised = false

    /** Peak times in milliseconds, only within the current window. */
    private val peaks = ArrayDeque<Long>()

    /**
     * Time of the last peak, `null` if there were none yet.
     *
     * Deliberately `Long?`, NOT `Long.MIN_VALUE`: `nowMs - Long.MIN_VALUE` overflows into a
     * negative number that is always below [MIN_PEAK_GAP_MS], so the first peak would always be
     * dropped and the detector would never fire. Don't "simplify" it back to a sentinel.
     */
    private var lastPeakMs: Long? = null

    /** Triggers are muted until this time; `null` means not muted. */
    private var mutedUntilMs: Long? = null

    /**
     * Feeds one accelerometer sample in m/s² (including gravity).
     *
     * @return `true` exactly on the sample where a shake is detected.
     */
    fun feed(x: Double, y: Double, z: Double, timestampNanos: Long): Boolean {
        val nowMs = timestampNanos / 1_000_000

        if (!gravityInitialised) {
            // The first sample seeds the gravity estimate; otherwise the filter starts from zero
            // and the first ~20 samples look like a violent jolt.
            gravityX = x
            gravityY = y
            gravityZ = z
            gravityInitialised = true
            return false
        }

        gravityX = GRAVITY_FILTER * gravityX + (1 - GRAVITY_FILTER) * x
        gravityY = GRAVITY_FILTER * gravityY + (1 - GRAVITY_FILTER) * y
        gravityZ = GRAVITY_FILTER * gravityZ + (1 - GRAVITY_FILTER) * z

        val linearX = x - gravityX
        val linearY = y - gravityY
        val linearZ = z - gravityZ
        val magnitudeG =
            sqrt(linearX * linearX + linearY * linearY + linearZ * linearZ) / EARTH_G

        val mutedUntil = mutedUntilMs
        if (mutedUntil != null && nowMs < mutedUntil) return false
        if (magnitudeG < thresholdG) return false

        val previousPeakMs = lastPeakMs
        if (previousPeakMs != null && nowMs - previousPeakMs < MIN_PEAK_GAP_MS) return false

        lastPeakMs = nowMs
        peaks.addLast(nowMs)
        while (peaks.isNotEmpty() && nowMs - peaks.first() > WINDOW_MS) {
            peaks.removeFirst()
        }

        if (peaks.size < requiredPeaks) return false

        mutedUntilMs = nowMs + DEBOUNCE_MS
        peaks.clear()
        lastPeakMs = null
        return true
    }

    /** Forgets accumulated peaks. Called when the monitor stops. */
    fun reset() {
        peaks.clear()
        lastPeakMs = null
        mutedUntilMs = null
        gravityInitialised = false
    }

    companion object {
        /** Sliding window all peaks must fit in, ms. */
        const val WINDOW_MS = 1_000L

        /** Minimum gap between peaks, ms: one jolt = one peak. */
        const val MIN_PEAK_GAP_MS = 100L

        /** Mute period after a trigger, ms. */
        const val DEBOUNCE_MS = 2_000L

        /** Low-pass filter coefficient for the gravity estimate. */
        const val GRAVITY_FILTER = 0.9

        /** m/s² in one g. */
        const val EARTH_G = 9.81
    }
}
