package io.snapbug.annotation

import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reviewing a bug video ends with the reporter drawing arrows on the extracted frames. Frames
 * past the first travel to the inspector with those arrows baked in (the wire format carries a
 * single flat annotation list, which the inspector paints over frame one only), so the baking
 * itself is the thing that has to actually mark the pixels.
 */
class BakedArrowTest {

    private val width = 200
    private val height = 100

    @Test
    fun arrowFromNormalizedData_marksTheFrame() {
        val frame = whiteFrame()

        // Same shape as a frame annotated on device: normalized geometry from AnnotationData.
        val arrow = AnnotationData(
            id = "ann-0",
            type = AnnotationDataType.ARROW,
            geometry = NormalizedGeometry(fromX = 0.1f, fromY = 0.5f, toX = 0.9f, toY = 0.5f),
        )

        val baked = exportBakedImage(frame, listOf(arrow), width, height)

        assertNotNull(baked, "arrow rendering must produce an image")
        val image = Image.makeFromEncoded(baked)
        assertEquals(width, image.width)
        assertEquals(height, image.height)
        assertTrue(
            nonWhitePixelCount(baked) > 0,
            "the baked frame is still blank — the arrow was not drawn onto it",
        )
    }

    @Test
    fun frameWithoutAnnotations_isLeftAlone() {
        val frame = whiteFrame()

        val baked = exportBakedImage(frame, emptyList(), width, height)

        assertNotNull(baked)
        assertEquals(0, nonWhitePixelCount(baked), "nothing was annotated, yet pixels changed")
    }

    private fun whiteFrame(): ByteArray {
        val surface = Surface.makeRasterN32Premul(width, height)
        surface.canvas.drawRect(
            org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()),
            Paint().apply { color = Color.WHITE },
        )
        val snapshot = surface.makeImageSnapshot()
        val bytes = requireNotNull(snapshot.encodeToData(EncodedImageFormat.PNG)).bytes
        snapshot.close()
        surface.close()
        return bytes
    }

    /** Counts pixels that are neither white nor transparent — i.e. drawn annotation strokes. */
    private fun nonWhitePixelCount(imageBytes: ByteArray): Int {
        val image = Image.makeFromEncoded(imageBytes)
        val bitmap = org.jetbrains.skia.Bitmap().apply {
            allocN32Pixels(image.width, image.height)
        }
        check(image.readPixels(bitmap)) { "could not read back the rendered pixels" }
        var count = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val pixel = bitmap.getColor(x, y)
                if (pixel != Color.WHITE && (pixel ushr 24) != 0) count++
            }
        }
        bitmap.close()
        image.close()
        return count
    }
}
