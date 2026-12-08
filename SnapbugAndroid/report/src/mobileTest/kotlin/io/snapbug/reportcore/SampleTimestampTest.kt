package io.snapbug.reportcore

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [selectSampleTimestampNanos] is pure — runs without a device or a sensor. Moved here from
 * `debug-feedback`'s `ShakeMonitorTimestampTest` (androidHostTest) when the function itself
 * moved to `report` (`mobileMain`) so `snapbug-lite` could share it too — see `LiteShake`.
 *
 * Covers both sides of the trade-off: `event.timestamp` is preferred (otherwise a main-thread
 * stall glues genuinely distinct peaks together — the original bug this function fixed), but
 * not blindly (otherwise a device with a mismatched sensor clock base collapses every sample
 * to the same millisecond — the bug that predated this function).
 */
class SampleTimestampTest {

    @Test
    fun `event timestamp wins when the two clocks roughly agree`() {
        val elapsedRealtimeNanos = 10_000_000_000L
        val eventTimestampNanos = elapsedRealtimeNanos - 20_000_000L // 20ms delivery latency

        assertEquals(
            eventTimestampNanos,
            selectSampleTimestampNanos(eventTimestampNanos, elapsedRealtimeNanos),
            "at a plausible divergence the HAL timestamp must win over the delivery one",
        )
    }

    @Test
    fun `event timestamp wins right at the plausibility boundary`() {
        val elapsedRealtimeNanos = 10_000_000_000L
        val eventTimestampNanos = elapsedRealtimeNanos - MAX_PLAUSIBLE_DRIFT_MS * 1_000_000L

        assertEquals(
            eventTimestampNanos,
            selectSampleTimestampNanos(eventTimestampNanos, elapsedRealtimeNanos),
            "right at the boundary the event timestamp must still win",
        )
    }

    @Test
    fun `elapsedRealtime wins when the event clock is in a different base`() {
        // Simulates a device where event.timestamp is the sensor's own clock since a recent
        // power-on, not nanoseconds since device boot: a small value unrelated to elapsedRealtimeNanos.
        val elapsedRealtimeNanos = 10_000_000_000L
        val eventTimestampNanos = 5_000_000L

        assertEquals(
            elapsedRealtimeNanos,
            selectSampleTimestampNanos(eventTimestampNanos, elapsedRealtimeNanos),
            "with a mismatched base the delivery timestamp must win, not the garbage HAL stamp",
        )
    }

    @Test
    fun `elapsedRealtime wins just past the plausibility boundary`() {
        val elapsedRealtimeNanos = 10_000_000_000L
        val eventTimestampNanos = elapsedRealtimeNanos - (MAX_PLAUSIBLE_DRIFT_MS + 1) * 1_000_000L

        assertEquals(
            elapsedRealtimeNanos,
            selectSampleTimestampNanos(eventTimestampNanos, elapsedRealtimeNanos),
            "one millisecond past the boundary, trust in the event timestamp must be gone",
        )
    }
}
