package io.snapbug.annotation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnnotationColorsTest {

    @Test
    fun paletteHasExpectedSize() {
        assertEquals(12, AnnotationColorPalette.size)
    }

    @Test
    fun everyPaletteColorIsFullyOpaque() {
        AnnotationColorPalette.forEach { argb ->
            val alpha = (argb shr 24) and 0xFF
            assertEquals(0xFF, alpha, "color $argb should be opaque")
        }
    }

    @Test
    fun paletteContainsCanonicalRedFirst() {
        assertEquals(0xFFFF0000.toInt(), AnnotationColorPalette.first())
    }

    @Test
    fun paletteHasNoDuplicates() {
        assertTrue(AnnotationColorPalette.toSet().size == AnnotationColorPalette.size)
    }
}
