package io.snapbug.sdk.debugfeedback.recorder

import io.snapbug.sdk.debugfeedback.internal.currentTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Thread-safe ring buffer that drops events older than [maxAgeMs] or beyond
 * [maxEvents]. Uses atomicfu SynchronizedObject for KMP compatibility.
 */
internal class EventBuffer(
    private val maxEvents: Int,
    private val maxAgeMs: Long,
) : SynchronizedObject() {
    private val deque = ArrayDeque<TimelineEvent>()

    fun add(event: TimelineEvent) {
        synchronized(this) {
            deque.addLast(event)
            trimLocked(now = currentTimeMillis())
        }
    }

    fun snapshot(): List<TimelineEvent> = synchronized(this) {
        trimLocked(now = currentTimeMillis())
        deque.toList()
    }

    fun clear() = synchronized(this) { deque.clear() }

    private fun trimLocked(now: Long) {
        while (deque.size > maxEvents) {
            deque.removeFirst()
        }
        val cutoff = now - maxAgeMs
        while (deque.isNotEmpty() && deque.first().tsMs < cutoff) {
            deque.removeFirst()
        }
    }
}
