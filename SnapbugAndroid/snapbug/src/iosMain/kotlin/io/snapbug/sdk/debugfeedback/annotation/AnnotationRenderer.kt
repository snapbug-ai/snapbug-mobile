@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.annotation

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.renderAnnotations
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.posix.memcpy

internal fun renderAnnotationsOnImage(
    imagePath: String,
    annotations: List<Annotation>,
): String {
    if (annotations.isEmpty()) return imagePath
    val data = NSFileManager.defaultManager.contentsAtPath(imagePath) ?: return imagePath
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isNotEmpty()) {
        bytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), data.bytes, data.length)
        }
    }
    val result = renderAnnotations(bytes, annotations) ?: return imagePath
    val resultData = result.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = result.size.toULong())
    }
    resultData.writeToFile(imagePath, atomically = true)
    return imagePath
}
