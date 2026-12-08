package io.snapbug.sdk.plugins.analytics

import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalyticsRingBufferTest {
    private fun item(i: Int) = AnalyticsItem(id = "$i", analyticsTableId = "t", eventName = "e$i", createdAt = i.toLong(), properties = emptyList())
    @Test fun keepsLastN() {
        val buf = AnalyticsRingBuffer(maxItems = 3)
        (1..5).forEach { buf.add(item(it)) }
        val snap = buf.snapshot()
        assertEquals(3, snap.size)
        assertEquals(listOf("e3", "e4", "e5"), snap.map { it.eventName })
    }
    @Test fun emptyByDefault() { assertTrue(AnalyticsRingBuffer(3).snapshot().isEmpty()) }
}
