@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package io.snapbug.sdk.network.core.mapper

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageBytesEncoderTest {
    private val bytes = byteArrayOf(1, 2, 3, 4, 5)

    @Test
    fun encodesWhenEnabledAndUnderCap() {
        assertEquals(Base64.encode(bytes), encodeImageOrNull(bytes, enabled = true, maxBytes = 100))
    }

    @Test
    fun nullWhenDisabled() {
        assertNull(encodeImageOrNull(bytes, enabled = false, maxBytes = 100))
    }

    @Test
    fun nullWhenOverCap() {
        assertNull(encodeImageOrNull(bytes, enabled = true, maxBytes = 3))
    }

    @Test
    fun nullWhenBytesNull() {
        assertNull(encodeImageOrNull(null, enabled = true, maxBytes = 100))
    }
}
