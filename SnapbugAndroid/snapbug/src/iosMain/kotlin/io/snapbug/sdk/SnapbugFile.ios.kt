package io.snapbug.sdk

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

actual class SnapbugFile(val path: String) {

    val name: String get() = path.substringAfterLast("/")

    fun exists(): Boolean =
        NSFileManager.defaultManager.fileExistsAtPath(path)
}

@io.snapbug.sdk.dsl.SnapbugMarker
@OptIn(ExperimentalForeignApi::class)
actual fun SnapbugFile.readBytes(): ByteArray {
    val data = NSData.dataWithContentsOfFile(path)
        ?: error("Cannot read file: $path")
    return ByteArray(data.length.toInt()).also { bytes ->
        if (bytes.isNotEmpty()) {
            bytes.usePinned { pinned ->
                memcpy(pinned.addressOf(0), data.bytes, data.length)
            }
        }
    }
}