package io.snapbug.sdk.debugfeedback.internal

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The overlay is created while [io.snapbug.sdk.Snapbug] is still starting up, and reading
 * the instance once left the bubble blind for the rest of its life: a stale status dot and
 * no room-not-found warning, because the state flow was never collected at all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AwaitValueTest {

    @Test
    fun `a value that only appears later is still picked up`() = runTest {
        var reads = 0
        var value: String? = null
        val awaited = async {
            awaitValue(attempts = 10, intervalMs = 100) { reads += 1; value }
        }

        runCurrent()
        assertEquals(1, reads, "the first read must not wait")

        value = "ready"
        advanceTimeBy(150)
        runCurrent()

        assertEquals("ready", awaited.await())
    }

    @Test
    fun `a value that never appears gives up instead of spinning forever`() = runTest {
        var reads = 0
        val awaited = async {
            awaitValue<String>(attempts = 3, intervalMs = 100) { reads += 1; null }
        }

        advanceTimeBy(10_000)
        runCurrent()

        assertNull(awaited.await())
        assertEquals(3, reads)
    }

    @Test
    fun `a reader that throws is treated as not ready yet`() = runTest {
        var reads = 0
        val awaited = async {
            awaitValue(attempts = 3, intervalMs = 100) {
                reads += 1
                if (reads < 3) throw IllegalStateException("not started") else "ready"
            }
        }

        advanceTimeBy(10_000)
        runCurrent()

        assertEquals("ready", awaited.await())
    }
}
