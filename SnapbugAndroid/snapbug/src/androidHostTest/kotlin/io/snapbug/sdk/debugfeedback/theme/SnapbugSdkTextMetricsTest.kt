package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class SnapbugSdkTextMetricsTest {

    @Test
    fun graphite_metric_values() {
        assertEquals(13.5.sp, SnapbugSdkTextMetrics.buttonSize)
        assertEquals(FontWeight.Medium, SnapbugSdkTextMetrics.buttonWeight)
        assertEquals(14.sp, SnapbugSdkTextMetrics.bodySize)
        assertEquals(21.7.sp, SnapbugSdkTextMetrics.bodyLineHeight)
        assertEquals(12.5.sp, SnapbugSdkTextMetrics.labelSize)
        assertEquals(FontWeight.Medium, SnapbugSdkTextMetrics.labelWeight)
    }

    @Test
    fun withSnapbugMetrics_maps_slots() {
        val t = Typography().withSnapbugMetrics()
        assertEquals(13.5.sp, t.labelLarge.fontSize)
        assertEquals(FontWeight.Medium, t.labelLarge.fontWeight)
        assertEquals(14.sp, t.bodyMedium.fontSize)
        assertEquals(21.7.sp, t.bodyMedium.lineHeight)
        assertEquals(14.sp, t.bodySmall.fontSize)
        assertEquals(12.5.sp, t.labelMedium.fontSize)
        assertEquals(FontWeight.Medium, t.labelMedium.fontWeight)
    }
}
