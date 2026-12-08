package io.snapbug.annotation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Characterization tests for the pure geometry in [ImageMapping] /
 * [computeImageMapping] / [pointToSegmentDistance].
 */
class ImageMappingTest {

    @Test
    fun canvasAndImageMappingAreInverse() {
        val mapping = ImageMapping(fitScale = 2f, offsetX = 10f, offsetY = 20f)

        assertEquals(50f, mapping.imageToCanvasX(20f)) // 20*2 + 10
        assertEquals(60f, mapping.imageToCanvasY(20f)) // 20*2 + 20
        // round trip canvas -> image -> canvas
        val cx = 123f
        assertEquals(cx, mapping.imageToCanvasX(mapping.canvasToImageX(cx)), 0.001f)
        val cy = 456f
        assertEquals(cy, mapping.imageToCanvasY(mapping.canvasToImageY(cy)), 0.001f)
    }

    @Test
    fun computeImageMappingReturnsNullForZeroCanvas() {
        assertNull(computeImageMapping(100, 200, Size.Zero))
    }

    @Test
    fun computeImageMappingReturnsNullForHalfZeroCanvas() {
        // A canvas with one zero dimension is not Size.Zero, but still yields
        // fitScale 0 → canvasToImage divides by zero → Infinity. Must be rejected.
        assertNull(computeImageMapping(100, 200, Size(0f, 100f)))
        assertNull(computeImageMapping(100, 200, Size(100f, 0f)))
    }

    @Test
    fun computeImageMappingReturnsNullForZeroImageSize() {
        assertNull(computeImageMapping(0, 0, Size(100f, 100f)))
        assertNull(computeImageMapping(100, 0, Size(100f, 100f)))
    }

    @Test
    fun computeImageMappingFitsWidthAndCentersVertically() {
        // image 100x100 into canvas 100x200 -> scale limited by width=1, centered vertically.
        val mapping = computeImageMapping(100, 100, Size(100f, 200f))!!
        assertEquals(1f, mapping.fitScale)
        assertEquals(0f, mapping.offsetX)
        // displayed height 100, canvas 200 -> (200-100)/2 = 50
        assertEquals(50f, mapping.offsetY)
    }

    @Test
    fun computeImageMappingFitsHeightAndCentersHorizontally() {
        // image 100x100 into canvas 300x100 -> scale limited by height=1, centered horizontally.
        val mapping = computeImageMapping(100, 100, Size(300f, 100f))!!
        assertEquals(1f, mapping.fitScale)
        assertEquals(100f, mapping.offsetX) // (300-100)/2
        assertEquals(0f, mapping.offsetY)
    }

    @Test
    fun computeImageMappingScalesDownToFitSmallerCanvas() {
        // image 200x100 into canvas 100x100 -> min(100/200, 100/100) = 0.5
        val mapping = computeImageMapping(200, 100, Size(100f, 100f))!!
        assertEquals(0.5f, mapping.fitScale)
        assertEquals(0f, mapping.offsetX)        // displayed width 100 == canvas width
        assertEquals(25f, mapping.offsetY)       // displayed height 50 -> (100-50)/2
    }

    @Test
    fun pointOnSegmentHasZeroDistance() {
        val a = Offset(0f, 0f)
        val b = Offset(10f, 0f)
        assertEquals(0f, pointToSegmentDistance(Offset(5f, 0f), a, b), 0.001f)
    }

    @Test
    fun perpendicularDistanceToSegmentInterior() {
        val a = Offset(0f, 0f)
        val b = Offset(10f, 0f)
        assertEquals(3f, pointToSegmentDistance(Offset(5f, 3f), a, b), 0.001f)
    }

    @Test
    fun distanceClampsToNearestEndpointBeyondSegment() {
        val a = Offset(0f, 0f)
        val b = Offset(10f, 0f)
        // point is past b along x; nearest is endpoint b at (10,0)
        val d = pointToSegmentDistance(Offset(20f, 0f), a, b)
        assertEquals(10f, d, 0.001f)
    }

    @Test
    fun distanceClampsToStartEndpointBeforeSegment() {
        val a = Offset(0f, 0f)
        val b = Offset(10f, 0f)
        val d = pointToSegmentDistance(Offset(-6f, 8f), a, b)
        // nearest is a (0,0); distance = sqrt(36+64) = 10
        assertTrue(d in 9.999f..10.001f)
    }
}
