package io.snapbug.reportcore

/**
 * Most plausible divergence between a sensor event's own HAL timestamp and the delivery
 * clock (e.g. Android's `SystemClock.elapsedRealtimeNanos`), ms.
 *
 * A legitimate HAL → delivery delay (even under a heavy main-thread stall) is well under
 * [ShakeAlgorithm.WINDOW_MS]: a shake, by definition, fits inside one second, so a sample
 * delayed longer than that is no longer useful to the detector anyway. A genuinely different
 * clock base (see [selectSampleTimestampNanos]'s KDoc — "the sensor's own clock" instead of
 * "since boot") diverges by orders of magnitude more in practice — either enormous (different
 * epochs) or close to zero (a clock starting from sensor power-on, not device boot). Hence the
 * margin is several times [ShakeAlgorithm.WINDOW_MS], not flush against it.
 */
@InternalSnapbugApi
const val MAX_PLAUSIBLE_DRIFT_MS = 5_000L

/**
 * Picks the timestamp for one accelerometer sample — a pure function, testable without a
 * device or a sensor.
 *
 * Prefers [eventTimestampNanos] (e.g. Android's `SensorEvent.timestamp`): the HAL stamps it at
 * the moment of the sample itself, not the dispatcher at delivery time — so it is not skewed
 * by several samples' delivery landing in a single burst after the main thread unblocks.
 *
 * Falls back to [elapsedRealtimeNanos] only when the two timestamps diverge by more than
 * [MAX_PLAUSIBLE_DRIFT_MS]: that means [eventTimestampNanos] is not on a "nanoseconds since
 * boot" base, and trusting it further is unsafe — the only timestamp left that works is
 * "now, at delivery", with the same (softer) degradation under a real main-thread stall.
 */
@InternalSnapbugApi
fun selectSampleTimestampNanos(eventTimestampNanos: Long, elapsedRealtimeNanos: Long): Long {
    val driftMs = kotlin.math.abs(elapsedRealtimeNanos - eventTimestampNanos) / 1_000_000
    return if (driftMs <= MAX_PLAUSIBLE_DRIFT_MS) eventTimestampNanos else elapsedRealtimeNanos
}
