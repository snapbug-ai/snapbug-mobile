package io.snapbug.sdk.plugins.analytics

import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Thread-safe bounded ring buffer retaining the most recent [maxItems] analytics
 * events so a JSON [snapshot] can be attached to a bug report (see
 * [SnapbugAnalyticsPlugin.snapshot]). Uses atomicfu [SynchronizedObject] for KMP
 * compatibility (mirrors `EventBuffer` in debug-feedback (`mobileMain`)).
 */
internal class AnalyticsRingBuffer(private val maxItems: Int = 200) {
    private val lock = SynchronizedObject()
    private val items = ArrayDeque<AnalyticsItem>()

    fun add(item: AnalyticsItem) = synchronized(lock) {
        items.addLast(item)
        while (items.size > maxItems) items.removeFirst()
    }

    fun snapshot(): List<AnalyticsItem> = synchronized(lock) { items.toList() }

    fun clear() = synchronized(lock) { items.clear() }
}
