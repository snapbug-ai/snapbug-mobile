package io.snapbug.annotation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MarkNumberingTest {

    private val arrow = Annotation.Arrow(10f, 20f, 30f, 40f)
    private val rect = Annotation.Rect(x = 5f, y = 6f, width = 7f, height = 8f)
    private val text = Annotation.TextLabel(1f, 1f, "t")

    /** Инспектор (wasm) держит копию этих значений — `MarkBadgesParityTest` пинует ту же пару. */
    @Test
    fun `badge constants shared with the inspector stay pinned`() {
        assertEquals(0.022f, BADGE_RADIUS_RATIO)
        assertEquals(0xFF1A1A1A.toInt(), BADGE_DIGIT_DARK)
    }

    @Test
    fun `number is list position plus one for arrows and rects only`() {
        val list = listOf(arrow, text, rect)
        assertEquals(1, markNumberAt(list, 0))
        assertNull(markNumberAt(list, 1))
        assertEquals(3, markNumberAt(list, 2))
        assertNull(markNumberAt(list, 5))
    }

    @Test
    fun `badge sits on the arrow tail and the rect top-left corner`() {
        assertEquals(10f to 20f, markBadgeAnchor(arrow))
        assertEquals(5f to 6f, markBadgeAnchor(rect))
        assertNull(markBadgeAnchor(text))
    }

    @Test
    fun `wire-level type names number only arrows and rects`() {
        assertEquals(true, isNumberedMarkType("arrow"))
        assertEquals(true, isNumberedMarkType("RECT"))
        assertEquals(false, isNumberedMarkType("text"))
        assertEquals(false, isNumberedMarkType("blur"))
        assertEquals(0.1f to 0.2f, markBadgeAnchor("arrow", 0.1f, 0.2f, 0.5f, 0.6f))
        // Рамку, натянутую справа налево, всё равно метим в верхнем левом углу.
        assertEquals(0.3f to 0.4f, markBadgeAnchor("rect", 0.7f, 0.8f, 0.3f, 0.4f))
        assertNull(markBadgeAnchor("text", 0f, 0f, 0f, 0f))
    }

    @Test
    fun `badge fill is the arrow colour - red for rects and colourless arrows`() {
        assertEquals(0xFF2196F3.toInt(), markBadgeFillArgb(arrow.copy(colorArgb = 0xFF2196F3.toInt())))
        assertEquals(BADGE_DEFAULT_FILL, markBadgeFillArgb(arrow))
        assertEquals(BADGE_DEFAULT_FILL, markBadgeFillArgb(rect))
    }

    @Test
    fun `digit is dark on light fills and white on the rest of the palette`() {
        val dark = setOf(0xFFFFFFFF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF9800.toInt())
        for (fill in AnnotationColorPalette) {
            val expected = if (fill in dark) BADGE_DIGIT_DARK else BADGE_DIGIT_LIGHT
            assertEquals(expected, badgeDigitArgb(fill), "fill #${(fill.toLong() and 0xFFFFFFFF).toString(16)}")
        }
        assertEquals(1f, perceivedLuminance(0xFFFFFFFF.toInt()), 1e-4f)
        assertEquals(0f, perceivedLuminance(0xFF000000.toInt()), 1e-4f)
    }
}
