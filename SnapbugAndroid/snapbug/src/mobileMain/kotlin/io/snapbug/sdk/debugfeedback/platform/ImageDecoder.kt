package io.snapbug.sdk.debugfeedback.platform

import androidx.compose.ui.graphics.ImageBitmap

/** Decode JPEG/PNG bytes into an [ImageBitmap], or null on failure. */
expect fun decodeImageBytes(bytes: ByteArray): ImageBitmap?
