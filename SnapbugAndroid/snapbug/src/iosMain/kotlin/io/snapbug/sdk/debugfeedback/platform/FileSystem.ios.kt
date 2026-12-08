@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

actual fun generateThumbnail(imageBytes: ByteArray, maxWidth: Int): ByteArray? {
    val nsData = imageBytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = imageBytes.size.toULong())
    }
    val image = UIImage.imageWithData(nsData) ?: return null
    val imgW = image.size.useContents { width }
    val imgH = image.size.useContents { height }
    val scale = maxWidth.toDouble() / imgW
    if (scale >= 1.0) return imageBytes
    val newW = maxWidth.toDouble()
    val newH = imgH * scale
    val newSize = CGSizeMake(newW, newH)
    UIGraphicsBeginImageContextWithOptions(newSize, false, 1.0)
    image.drawInRect(CGRectMake(0.0, 0.0, newW, newH))
    val thumb = UIGraphicsGetImageFromCurrentImageContext()
    UIGraphicsEndImageContext()
    if (thumb == null) return null
    val jpeg = UIImageJPEGRepresentation(thumb, 0.7) ?: return null
    return jpeg.toByteArray()
}

actual fun readFileBytes(path: String): ByteArray? {
    val data = NSData.create(contentsOfFile = path) ?: return null
    return data.toByteArray()
}

actual fun writeFileBytes(path: String, bytes: ByteArray) {
    val parentDir = path.substringBeforeLast('/')
    val fm = NSFileManager.defaultManager
    if (!fm.fileExistsAtPath(parentDir)) {
        fm.createDirectoryAtPath(parentDir, withIntermediateDirectories = true, attributes = null, error = null)
    }
    val nsData = bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
    }
    nsData.writeToFile(path, atomically = true)
}

actual fun deleteFile(path: String) {
    NSFileManager.defaultManager.removeItemAtPath(path, error = null)
}

actual fun fileExists(path: String): Boolean =
    NSFileManager.defaultManager.fileExistsAtPath(path)

actual fun copyFile(src: String, dst: String): Boolean {
    val fm = NSFileManager.defaultManager
    if (!fm.fileExistsAtPath(src)) return false
    val parentDir = dst.substringBeforeLast('/')
    if (!fm.fileExistsAtPath(parentDir)) {
        fm.createDirectoryAtPath(parentDir, withIntermediateDirectories = true, attributes = null, error = null)
    }
    fm.removeItemAtPath(dst, error = null)
    return fm.copyItemAtPath(src, toPath = dst, error = null)
}

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    val bytes = ByteArray(size)
    bytes.usePinned { pinned ->
        memcpy(pinned.addressOf(0), this@toByteArray.bytes, length)
    }
    return bytes
}
