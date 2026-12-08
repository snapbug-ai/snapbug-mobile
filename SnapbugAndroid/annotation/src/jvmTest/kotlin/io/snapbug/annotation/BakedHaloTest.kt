package io.snapbug.annotation

import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The exported (baked) image carries the same white halo under an arrow as the on-screen canvas,
 * so the mark looks the same in the app, the report package and the Jira export.
 */
class BakedHaloTest {

    private val size = 1000

    @Test
    fun bakedArrow_hasWhiteHaloAlongsideTheShaft() {
        // Horizontal arrow across a black frame at y = 500.
        val arrow = newArrow(
            androidx.compose.ui.geometry.Offset(100f, 500f),
            androidx.compose.ui.geometry.Offset(900f, 500f),
        )
        val out = Image.makeFromEncoded(renderAnnotations(blackFrame(), listOf(arrow))!!)
        val bitmap = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(size, size) }
        check(out.readPixels(bitmap))

        val strokeW = size * 0.011f // renderer stroke for a 1000px frame
        // Centre of the shaft is the mark color.
        assertEquals(0xFFFF3B30.toInt(), bitmap.getColor(300, 500))
        // Just outside the shaft, still inside the halo: white.
        val ringY = 500 + (strokeW / 2f + (haloWidthFor(strokeW) - strokeW) / 4f).toInt()
        assertEquals(Color.WHITE, bitmap.getColor(300, ringY))
        // Well outside the halo: untouched black.
        assertEquals(Color.BLACK, bitmap.getColor(300, 500 + haloWidthFor(strokeW).toInt() + 4))
        bitmap.close()
        out.close()
    }

    private fun blackFrame(): ByteArray {
        val surface = Surface.makeRasterN32Premul(size, size)
        surface.canvas.drawRect(
            org.jetbrains.skia.Rect.makeWH(size.toFloat(), size.toFloat()),
            Paint().apply { color = Color.BLACK },
        )
        val snapshot = surface.makeImageSnapshot()
        val bytes = requireNotNull(snapshot.encodeToData(EncodedImageFormat.PNG)).bytes
        snapshot.close()
        surface.close()
        return bytes
    }
}
