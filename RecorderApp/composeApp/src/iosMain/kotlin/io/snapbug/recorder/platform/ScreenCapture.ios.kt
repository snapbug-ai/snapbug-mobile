@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.recorder.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.posix.memcpy

actual class ScreenCapture {

    actual suspend fun capture(): ByteArray? {
        return try {
            val window = findAppWindow() ?: return null
            val bounds = window.bounds
            val boundsSize = bounds.useContents { CGSizeMake(size.width, size.height) }
            val renderer = UIGraphicsImageRenderer(
                size = boundsSize,
                format = UIGraphicsImageRendererFormat().apply {
                    scale = UIScreen.mainScreen.scale
                },
            )

            val image = renderer.imageWithActions { _ ->
                window.drawViewHierarchyInRect(bounds, afterScreenUpdates = true)
            }

            val jpegData = UIImageJPEGRepresentation(image, 0.85) ?: return null
            jpegData.toByteArray()
        } catch (_: Throwable) {
            null
        }
    }

    private fun findAppWindow(): UIWindow? {
        val scenes = UIApplication.sharedApplication.connectedScenes as? Set<*> ?: return null
        for (scene in scenes) {
            if (scene is UIWindowScene) {
                val windows = scene.windows as? List<*> ?: continue
                for (window in windows) {
                    if (window is UIWindow && !window.isHidden()) {
                        return window
                    }
                }
            }
        }
        return null
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val bytes = ByteArray(size)
        if (size > 0) {
            bytes.usePinned { pinned ->
                memcpy(pinned.addressOf(0), this@toByteArray.bytes, length)
            }
        }
        return bytes
    }
}
