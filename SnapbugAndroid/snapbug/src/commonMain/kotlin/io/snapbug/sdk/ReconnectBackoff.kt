package io.snapbug.sdk

/**
 * Exponential backoff for connection retries: each failed attempt doubles the
 * delay up to [maxDelayMs]; a successful connection resets it to [initialDelayMs].
 * Keeps a device that cannot reach its peer (dead room code, inspector offline)
 * from hammering the relay with a fixed-cadence retry loop forever.
 */
internal class ReconnectBackoff(
    private val initialDelayMs: Long = 3_000,
    private val maxDelayMs: Long = 60_000,
) {
    private var nextMs = initialDelayMs

    fun nextDelayMs(): Long {
        val current = nextMs
        nextMs = (nextMs * 2).coerceAtMost(maxDelayMs)
        return current
    }

    fun reset() {
        nextMs = initialDelayMs
    }
}
