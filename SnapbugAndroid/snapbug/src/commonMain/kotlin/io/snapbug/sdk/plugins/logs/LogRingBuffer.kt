package io.snapbug.sdk.plugins.logs

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Thread-safe bounded ring buffer retaining the most recent [maxLines] captured log
 * lines so a text [snapshot] can be attached to a bug report (see
 * [SnapbugLogsPlugin.recentLines]). Uses atomicfu [SynchronizedObject] for KMP
 * compatibility (mirrors `AnalyticsRingBuffer` in `:analytics` and `NetworkRingBuffer`
 * in `:network:core`).
 */
internal class LogRingBuffer(private val maxLines: Int = 1000) {
    private val lock = SynchronizedObject()
    private val lines = ArrayDeque<String>()

    fun add(line: String) = synchronized(lock) {
        lines.addLast(line)
        while (lines.size > maxLines) lines.removeFirst()
    }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun clear() = synchronized(lock) { lines.clear() }
}
