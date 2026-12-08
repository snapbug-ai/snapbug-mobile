package io.snapbug.annotation

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Characterization tests for the pure coordinate / color / serialization logic in [AnnotationData].
 */
class AnnotationDataTest {

    // --- Arrow: normalization + hex color round-trip ----------------------

    @Test
    fun arrowToAnnotationDataNormalizesPixelCoordinates() {
        val arrow = Annotation.Arrow(
            fromX = 50f, fromY = 100f,
            toX = 150f, toY = 200f,
            label = "tap here",
            colorArgb = 0xFFFF0000.toInt(),
        )

        val data = arrow.toAnnotationData(imageWidth = 200f, imageHeight = 400f, id = "a1")

        assertEquals("a1", data.id)
        assertEquals(AnnotationDataType.ARROW, data.type)
        assertEquals("tap here", data.label)
        assertEquals("#FF0000", data.color)
        assertEquals(0.25f, data.geometry.fromX)
        assertEquals(0.25f, data.geometry.fromY)
        assertEquals(0.75f, data.geometry.toX)
        assertEquals(0.5f, data.geometry.toY)
        assertNull(data.text)
    }

    @Test
    fun arrowWithDefaultColorEmitsNullColor() {
        val arrow = Annotation.Arrow(fromX = 0f, fromY = 0f, toX = 10f, toY = 10f, colorArgb = 0)
        val data = arrow.toAnnotationData(imageWidth = 100f, imageHeight = 100f, id = "x")
        assertNull(data.color)
    }

    @Test
    fun arrowRoundTripPreservesPixelCoordinatesWhenCanvasMatchesImage() {
        val arrow = Annotation.Arrow(
            fromX = 12f, fromY = 34f,
            toX = 56f, toY = 78f,
            label = "lbl",
            colorArgb = 0xFF2196F3.toInt(),
        )
        val w = 320f
        val h = 640f

        val restored = arrow.toAnnotationData(w, h, "id").toAnnotation(w, h)

        assertTrue(restored is Annotation.Arrow)
        assertEquals(arrow.fromX, restored.fromX, 0.01f)
        assertEquals(arrow.fromY, restored.fromY, 0.01f)
        assertEquals(arrow.toX, restored.toX, 0.01f)
        assertEquals(arrow.toY, restored.toY, 0.01f)
        assertEquals("lbl", restored.label)
        assertEquals(0xFF2196F3.toInt(), restored.colorArgb)
    }

    // --- Rect -------------------------------------------------------------

    @Test
    fun rectToAnnotationDataStoresCornersNormalized() {
        val rect = Annotation.Rect(x = 20f, y = 40f, width = 60f, height = 80f, label = "box")
        val data = rect.toAnnotationData(imageWidth = 200f, imageHeight = 400f, id = "r")

        assertEquals(AnnotationDataType.RECT, data.type)
        assertEquals(0.1f, data.geometry.fromX)
        assertEquals(0.1f, data.geometry.fromY)
        assertEquals(0.4f, data.geometry.toX) // (20+60)/200
        assertEquals(0.3f, data.geometry.toY) // (40+80)/400
        assertEquals("box", data.label)
        assertNull(data.color) // Rect conversion never sets color
    }

    @Test
    fun rectRoundTripRebuildsWidthAndHeightFromCorners() {
        val rect = Annotation.Rect(x = 10f, y = 20f, width = 30f, height = 40f, label = "b")
        val w = 100f
        val h = 200f

        val restored = rect.toAnnotationData(w, h, "id").toAnnotation(w, h)
        assertTrue(restored is Annotation.Rect)
        assertEquals(10f, restored.x, 0.01f)
        assertEquals(20f, restored.y, 0.01f)
        assertEquals(30f, restored.width, 0.01f)
        assertEquals(40f, restored.height, 0.01f)
        assertEquals("b", restored.label)
    }

    // --- Blur -------------------------------------------------------------

    @Test
    fun blurToAnnotationDataHasNoColorOrLabel() {
        val blur = Annotation.Blur(x = 0f, y = 0f, width = 50f, height = 50f)
        val data = blur.toAnnotationData(imageWidth = 100f, imageHeight = 100f, id = "bl")
        assertEquals(AnnotationDataType.BLUR, data.type)
        assertNull(data.color)
        assertNull(data.label)
        assertNull(data.text)
        assertEquals(0.5f, data.geometry.toX)
        assertEquals(0.5f, data.geometry.toY)
    }

    // --- TextLabel --------------------------------------------------------

    @Test
    fun textLabelToAnnotationDataCollapsesGeometryToPoint() {
        val text = Annotation.TextLabel(x = 30f, y = 60f, text = "hello")
        val data = text.toAnnotationData(imageWidth = 300f, imageHeight = 600f, id = "t")

        assertEquals(AnnotationDataType.TEXT, data.type)
        assertEquals("hello", data.text)
        assertEquals(0.1f, data.geometry.fromX)
        assertEquals(0.1f, data.geometry.fromY)
        // from == to for a text point
        assertEquals(data.geometry.fromX, data.geometry.toX)
        assertEquals(data.geometry.fromY, data.geometry.toY)
    }

    @Test
    fun textLabelRoundTripUsesEmptyStringWhenTextMissing() {
        val data = AnnotationData(
            id = "t",
            type = AnnotationDataType.TEXT,
            geometry = NormalizedGeometry(0.2f, 0.3f, 0.2f, 0.3f),
            text = null,
        )
        val restored = data.toAnnotation(canvasWidth = 100f, canvasHeight = 100f)
        assertTrue(restored is Annotation.TextLabel)
        assertEquals("", restored.text)
        assertEquals(20f, restored.x, 0.01f)
        assertEquals(30f, restored.y, 0.01f)
    }

    // --- Degenerate image size (must never emit non-finite floats) -------

    @Test
    fun toAnnotationDataNeverEmitsNonFiniteWhenImageSizeIsZero() {
        // A zero-sized canvas/image used to produce Infinity/NaN via division
        // by zero, which crashed kotlinx.serialization (JSON forbids non-finite).
        val arrow = Annotation.Arrow(fromX = 50f, fromY = 100f, toX = 150f, toY = 200f)
        val data = arrow.toAnnotationData(imageWidth = 0f, imageHeight = 0f, id = "z")

        assertTrue(data.geometry.fromX.isFinite(), "fromX must be finite")
        assertTrue(data.geometry.fromY.isFinite(), "fromY must be finite")
        assertTrue(data.geometry.toX.isFinite(), "toX must be finite")
        assertTrue(data.geometry.toY.isFinite(), "toY must be finite")

        // Must round-trip through strict JSON without throwing.
        val encoded = Json.encodeToString(AnnotationData.serializer(), data)
        assertTrue(encoded.contains("\"geometry\""), encoded)
    }

    @Test
    fun rectToAnnotationDataIsFiniteWhenImageSizeIsZero() {
        val rect = Annotation.Rect(x = 20f, y = 40f, width = 60f, height = 80f)
        val data = rect.toAnnotationData(imageWidth = 0f, imageHeight = 0f, id = "z")
        assertTrue(data.geometry.fromX.isFinite())
        assertTrue(data.geometry.toY.isFinite())
        Json.encodeToString(AnnotationData.serializer(), data) // must not throw
    }

    @Test
    fun toAnnotationDataNeverEmitsNonFiniteWhenCoordinateIsInfinite() {
        // Real crash repro: the image size is valid, but the annotation coordinate
        // itself is already Infinity (a degenerate canvas→image mapping produced it
        // upstream). Dividing Infinity by a finite dimension stays Infinity, which
        // strict JSON rejects → FATAL during report send. The numerator must be
        // guarded too, not only the divisor.
        val arrow = Annotation.Arrow(
            fromX = Float.POSITIVE_INFINITY, fromY = Float.NEGATIVE_INFINITY,
            toX = Float.NaN, toY = 200f,
            colorArgb = 0xFFFF0000.toInt(),
        )
        val data = arrow.toAnnotationData(imageWidth = 1080f, imageHeight = 2340f, id = "inf")

        assertTrue(data.geometry.fromX.isFinite(), "fromX must be finite")
        assertTrue(data.geometry.fromY.isFinite(), "fromY must be finite")
        assertTrue(data.geometry.toX.isFinite(), "toX must be finite")
        assertTrue(data.geometry.toY.isFinite(), "toY must be finite")

        // Must round-trip through strict JSON without throwing.
        val encoded = Json.encodeToString(AnnotationData.serializer(), data)
        assertTrue(encoded.contains("\"geometry\""), encoded)
    }

    // --- Color parsing edge cases ----------------------------------------

    @Test
    fun colorHexUsesUppercaseAndZeroPadsLowComponents() {
        // r=1, g=2, b=3 -> needs zero padding to two hex digits each
        val arrow = Annotation.Arrow(0f, 0f, 1f, 1f, colorArgb = (0xFF shl 24) or (1 shl 16) or (2 shl 8) or 3)
        val data = arrow.toAnnotationData(10f, 10f, "c")
        assertEquals("#010203", data.color)
    }

    @Test
    fun arrowColorRoundTripAddsOpaqueAlpha() {
        // toArgbColor always sets alpha to 0xFF
        val data = AnnotationData(
            id = "c",
            type = AnnotationDataType.ARROW,
            color = "#0A141E",
            geometry = NormalizedGeometry(0f, 0f, 1f, 1f),
        )
        val restored = data.toAnnotation(10f, 10f) as Annotation.Arrow
        assertEquals((0xFF shl 24) or (0x0A shl 16) or (0x14 shl 8) or 0x1E, restored.colorArgb)
    }

    // --- Serialization (uses the generated @Serializable + SerialName) ----

    @Test
    fun annotationDataSerializesTypeUsingSerialName() {
        val json = Json
        val data = AnnotationData(
            id = "id-1",
            type = AnnotationDataType.ARROW,
            color = "#FF0000",
            geometry = NormalizedGeometry(0.1f, 0.2f, 0.3f, 0.4f),
            label = "go",
        )
        val encoded = json.encodeToString(AnnotationData.serializer(), data)
        assertTrue(encoded.contains("\"arrow\""), "type should serialize via @SerialName: $encoded")

        val decoded = json.decodeFromString(AnnotationData.serializer(), encoded)
        assertEquals(data, decoded)
    }
}
