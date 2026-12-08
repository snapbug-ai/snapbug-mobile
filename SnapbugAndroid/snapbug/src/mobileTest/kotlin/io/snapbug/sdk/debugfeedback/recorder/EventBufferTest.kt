package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventBufferTest {

    private fun tap(ts: Long) = TimelineEvent.Tap(tsMs = ts, screen = "Home", x = 1, y = 2, target = null)

    @Test
    fun keepsOnlyMostRecentMaxEvents() {
        // huge maxAge so age trimming never applies; events use a near-"now" timestamp
        val buffer = EventBuffer(maxEvents = 3, maxAgeMs = Long.MAX_VALUE)
        val base = nowApprox()
        repeat(5) { buffer.add(tap(base + it)) }

        val snapshot = buffer.snapshot()
        assertEquals(3, snapshot.size)
        // FIFO: the two oldest were dropped, last three remain in order
        assertEquals(listOf(base + 2, base + 3, base + 4), snapshot.map { it.tsMs })
    }

    @Test
    fun dropsEventsOlderThanMaxAge() {
        // tiny maxAge + a timestamp far in the past => cutoff drops it on snapshot
        val buffer = EventBuffer(maxEvents = 100, maxAgeMs = 1_000L)
        buffer.add(tap(0L)) // way older than now - 1s
        buffer.add(tap(nowApprox()))

        val snapshot = buffer.snapshot()
        assertEquals(1, snapshot.size)
        assertTrue(snapshot.single().tsMs > 0L)
    }

    @Test
    fun clearEmptiesBuffer() {
        val buffer = EventBuffer(maxEvents = 10, maxAgeMs = Long.MAX_VALUE)
        buffer.add(tap(nowApprox()))
        buffer.clear()
        assertTrue(buffer.snapshot().isEmpty())
    }

    @Test
    fun emptyBufferSnapshotIsEmpty() {
        assertTrue(EventBuffer(maxEvents = 5, maxAgeMs = Long.MAX_VALUE).snapshot().isEmpty())
    }

    // A timestamp comfortably in the "recent" window. We can't read the internal
    // clock, but any large value works since the tests use Long.MAX_VALUE maxAge
    // for the recency cases.
    private fun nowApprox(): Long = 10_000_000_000_000L
}
