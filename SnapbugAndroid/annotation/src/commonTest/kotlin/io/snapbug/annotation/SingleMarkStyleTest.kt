package io.snapbug.annotation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The annotation screen has one tool (arrow) and one mark color: every new arrow is drawn in
 * the design-token red, and the color no longer "advances" through the palette from arrow to
 * arrow. The palette itself stays public API.
 */
class SingleMarkStyleTest {

    @Test
    fun `new arrow uses the mark color token`() {
        val arrow = newArrow(Offset(1f, 2f), Offset(30f, 40f))
        assertEquals(0xFFFF3B30.toInt(), arrow.colorArgb)
        assertEquals(1f, arrow.fromX)
        assertEquals(2f, arrow.fromY)
        assertEquals(30f, arrow.toX)
        assertEquals(40f, arrow.toY)
        assertNull(arrow.label)
        assertNull(arrow.voiceClip)
    }

    @Test
    fun `consecutive arrows share one color`() {
        val first = newArrow(Offset(0f, 0f), Offset(10f, 10f))
        val second = newArrow(Offset(5f, 5f), Offset(50f, 50f))
        assertEquals(first.colorArgb, second.colorArgb)
    }

    /**
     * Drawing an arrow adds it straight away, uncommented: the creation path the screen calls on
     * drag end is [newArrow], which has no label — there is no dialog step in between (the
     * screen's label/text/edit dialog state was deleted).
     */
    @Test
    fun `drawn arrow is added without a comment step`() {
        val annotations = mutableListOf<Annotation>()
        annotations.add(newArrow(Offset(0f, 0f), Offset(40f, 40f), voiceClip = 2))
        val added = annotations.single() as Annotation.Arrow
        assertNull(added.label)
        assertEquals(2, added.voiceClip)
    }

    @Test
    fun `old mark with its own color keeps it`() {
        val blue = 0xFF2196F3.toInt()
        val old = Annotation.Arrow(0f, 0f, 10f, 10f, colorArgb = blue)
        assertEquals(Color(blue), markColorOf(old))
    }

    @Test
    fun `mark without a color falls back to the mark token`() {
        assertEquals(AnnotationMarkColor, markColorOf(Annotation.Arrow(0f, 0f, 10f, 10f)))
        assertEquals(AnnotationMarkColor, markColorOf(Annotation.Rect(0f, 0f, 10f, 10f)))
        assertEquals(0xFFFF3B30.toInt(), AnnotationMarkColor.toArgb())
    }

    @Test
    fun `halo is wider than the arrow it rings`() {
        assertTrue(haloWidthFor(4f) > 4f)
        assertTrue(haloHeadOutlineWidthFor(4f) > 0f)
        assertTrue(haloWidthFor(4f, SELECTED_HALO_WIDTH_RATIO) > haloWidthFor(4f))
    }

    @Test
    fun `color palette stays public`() {
        assertTrue(AnnotationColorPalette.isNotEmpty())
    }
}
