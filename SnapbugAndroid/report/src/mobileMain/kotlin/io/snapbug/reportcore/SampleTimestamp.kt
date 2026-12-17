package io.snapbug.reportcore

/**
 * Largest plausible divergence, in ms, between a sensor event's HAL timestamp and the delivery
 * clock (e.g. `SystemClock.elapsedRealtimeNanos`). A real delivery delay stays well under
 * [ShakeAlgorithm.WINDOW_MS]; a different clock base diverges by orders of magnitude more, so
 * the margin is set several times above the window.
 */
@InternalSnapbugApi
const val MAX_PLAUSIBLE_DRIFT_MS = 5_000L

/**
 * Picks the timestamp for one accelerometer sample.
 *
 * Prefers [eventTimestampNanos] (e.g. `SensorEvent.timestamp`), stamped by the HAL at sample
 * time, so it is not skewed when several samples are delivered in one burst after the main
 * thread unblocks. Falls back to [elapsedRealtimeNanos] when the two diverge by more than
 * [MAX_PLAUSIBLE_DRIFT_MS], which means the event timestamp is not on a since-boot base.
 */
@InternalSnapbugApi
fun selectSampleTimestampNanos(eventTimestampNanos: Long, elapsedRealtimeNanos: Long): Long {
    val driftMs = kotlin.math.abs(elapsedRealtimeNanos - eventTimestampNanos) / 1_000_000
    return if (driftMs <= MAX_PLAUSIBLE_DRIFT_MS) eventTimestampNanos else elapsedRealtimeNanos
}
