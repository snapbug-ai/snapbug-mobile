package io.snapbug.sdk.network.core

import kotlin.test.Test
import kotlin.test.assertTrue

class NetworkRingBufferTest {
    @Test fun capsByCount() {
        val buf = NetworkRingBuffer(maxItems = 2, maxTotalBytes = 1_000_000)
        (1..5).forEach { buf.addRaw("call$it", 10) }
        assertTrue(buf.snapshotRaw().size == 2)
    }
    @Test fun capsByTotalBytes() {
        val buf = NetworkRingBuffer(maxItems = 100, maxTotalBytes = 100)
        (1..10).forEach { buf.addRaw("x".repeat(30), 30) }
        assertTrue(buf.snapshotRaw().sumOf { it.length } <= 100 + 30)  // выселяет старые пока не влезет
    }
}
