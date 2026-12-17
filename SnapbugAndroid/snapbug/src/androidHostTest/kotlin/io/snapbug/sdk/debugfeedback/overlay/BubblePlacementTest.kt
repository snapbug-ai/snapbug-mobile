package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * After a screen size change the button must stay on screen and at its edge. Numbers are from
 * a real Samsung SM-G973F: 1080×2280, button 147 px, margin 11 px.
 */
class BubblePlacementTest {

    private fun place(x: Int, y: Int, oldWidth: Int, newWidth: Int, newHeight: Int) =
        bubblePositionAfterResize(
            current = BubblePosition(x, y),
            bubbleSize = 147,
            oldWidth = oldWidth,
            newWidth = newWidth,
            newHeight = newHeight,
            margin = 11,
        )

    @Test
    fun `right edge bubble from landscape comes back on screen in portrait`() {
        // Measured on the device: the window sat at x=1986 with a portrait width of 1080.
        assertEquals(BubblePosition(922, 423), place(x = 1986, y = 423, oldWidth = 2280, newWidth = 1080, newHeight = 2280))
    }

    @Test
    fun `right edge bubble from portrait stays at the right edge in landscape`() {
        assertEquals(BubblePosition(2122, 700), place(x = 922, y = 700, oldWidth = 1080, newWidth = 2280, newHeight = 1080))
    }

    @Test
    fun `left edge bubble keeps its x`() {
        assertEquals(BubblePosition(11, 300), place(x = 11, y = 300, oldWidth = 2280, newWidth = 1080, newHeight = 2280))
    }

    @Test
    fun `bubble below the new bottom edge is pulled up`() {
        assertEquals(BubblePosition(11, 933), place(x = 11, y = 1900, oldWidth = 1080, newWidth = 2280, newHeight = 1080))
    }
}
