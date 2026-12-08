package io.snapbug.sdk.network.core

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Thread-safe bounded ring buffer retaining the most recent network request/response
 * events (as pre-serialized JSON strings) so a JSON [snapshotRaw] array can be attached
 * to a bug report (see [SnapbugNetworkPlugin.snapshot]). Bounded by BOTH item count
 * ([maxItems]) AND total byte size ([maxTotalBytes]) — bodies can be large (base64
 * images, big payloads), so a byte cap alone is not enough and a count cap alone is not
 * enough. Uses atomicfu [SynchronizedObject] for KMP compatibility (mirrors
 * `AnalyticsRingBuffer` in `:analytics`).
 */
internal class NetworkRingBuffer(
    private val maxItems: Int = 50,
    private val maxTotalBytes: Int = 512 * 1024,
) {
    private class Entry(val json: String, val bytes: Int)

    private val lock = SynchronizedObject()
    private val items = ArrayDeque<Entry>()
    private var totalBytes: Int = 0

    fun addRaw(json: String, bytes: Int) = synchronized(lock) {
        items.addLast(Entry(json, bytes))
        totalBytes += bytes
        while (items.size > maxItems || totalBytes > maxTotalBytes) {
            val removed = items.removeFirstOrNull() ?: break
            totalBytes -= removed.bytes
        }
    }

    fun snapshotRaw(): List<String> = synchronized(lock) { items.map { it.json } }

    fun clear() = synchronized(lock) {
        items.clear()
        totalBytes = 0
    }
}
