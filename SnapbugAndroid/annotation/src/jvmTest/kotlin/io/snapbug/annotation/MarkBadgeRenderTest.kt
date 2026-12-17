package io.snapbug.annotation

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class MarkBadgeRenderTest {

    private fun whitePng(size: Int): ByteArray {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, size, size)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun isReddish(rgb: Int): Boolean {
        val c = Color(rgb)
        return c.red > 180 && c.green < 110 && c.blue < 110
    }

    @Test
    fun `rect gets a filled numbered badge on its top-left corner`() {
        val out = renderAnnotations(whitePng(1000), listOf(Annotation.Rect(300f, 300f, 400f, 400f)))!!
        val img = ImageIO.read(ByteArrayInputStream(out))
        // Inside the rect near the corner but off the digit: without a badge it would be white.
        assertTrue(isReddish(img.getRGB(300 + 14, 300 + 14)), "badge fill expected inside the corner")
    }

    @Test
    fun `white arrow gets a dark digit on its badge`() {
        val img0 = BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB)
        img0.createGraphics().apply { color = Color(128, 128, 128); fillRect(0, 0, 1000, 1000); dispose() }
        val png = ByteArrayOutputStream().also { ImageIO.write(img0, "png", it) }.toByteArray()
        val white = Annotation.Arrow(300f, 300f, 800f, 800f, colorArgb = 0xFFFFFFFF.toInt())
        val img = ImageIO.read(ByteArrayInputStream(renderAnnotations(png, listOf(white))!!))
        val r = (1000 * BADGE_RADIUS_RATIO).toInt()
        var dark = 0
        for (y in 300 - r..300 + r) for (x in 300 - r..300 + r) {
            val c = Color(img.getRGB(x, y))
            if (c.red < 70 && c.green < 70 && c.blue < 70) dark++
        }
        assertTrue(dark > 10, "expected dark digit pixels inside a white badge, got $dark")
    }
}
