package io.snapbug.sdk

import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectBackoffTest {

    @Test
    fun doublesEachAttemptUpToCap() {
        val backoff = ReconnectBackoff(initialDelayMs = 3_000, maxDelayMs = 60_000)
        val delays = List(7) { backoff.nextDelayMs() }
        assertEquals(listOf(3_000L, 6_000L, 12_000L, 24_000L, 48_000L, 60_000L, 60_000L), delays)
    }

    @Test
    fun resetReturnsToInitialDelay() {
        val backoff = ReconnectBackoff(initialDelayMs = 3_000, maxDelayMs = 60_000)
        repeat(5) { backoff.nextDelayMs() }
        backoff.reset()
        assertEquals(3_000L, backoff.nextDelayMs())
        assertEquals(6_000L, backoff.nextDelayMs())
    }
}
