package io.snapbug.reportcore

import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenshotScaleTest {

    @Test
    fun `a portrait capture bigger than the cap is scaled down preserving aspect ratio`() {
        assertEquals(576 to 1280, ScreenshotScale.targetSize(1440, 3200))
    }

    @Test
    fun `a capture already within the cap is left unchanged`() {
        assertEquals(800 to 600, ScreenshotScale.targetSize(800, 600))
    }

    @Test
    fun `a capture exactly at the cap on its longest side is left unchanged`() {
        assertEquals(1280 to 960, ScreenshotScale.targetSize(1280, 960))
    }

    @Test
    fun `a landscape capture bigger than the cap scales its longest side - the width - down`() {
        assertEquals(1280 to 576, ScreenshotScale.targetSize(3200, 1440))
    }

    @Test
    fun `a custom max dimension is honoured`() {
        assertEquals(320 to 240, ScreenshotScale.targetSize(640, 480, maxDimensionPx = 320))
    }
}
