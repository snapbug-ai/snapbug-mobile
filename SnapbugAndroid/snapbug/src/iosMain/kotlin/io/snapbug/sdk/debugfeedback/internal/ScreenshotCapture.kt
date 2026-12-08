@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.internal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene

internal object ScreenshotCapture {

    /**
     * Captures the key window contents as a JPEG file.
     * Returns the file path or null if capture failed.
     *
     * [overlayWindow] is temporarily hidden during capture to avoid
     * including the FAB in the screenshot, then put back as it was — since SNA-271 the bubble is
     * usually hidden already (no bubble by default), and capture must not reveal it.
     */
    fun capture(taskId: String, overlayWindow: UIWindow?): String? {
        val wasHidden = overlayWindow?.hidden ?: true
        return try {
            // Hide our overlay window BEFORE finding app window
            overlayWindow?.setHidden(true)

            val window = findAppWindow(overlayWindow) ?: run {
                overlayWindow?.setHidden(wasHidden)
                return null
            }
            val bounds = window.bounds

            val boundsSize = bounds.useContents { CGSizeMake(size.width, size.height) }
            val renderer = UIGraphicsImageRenderer(
                size = boundsSize,
                format = UIGraphicsImageRendererFormat().apply {
                    scale = UIScreen.mainScreen.scale
                }
            )

            val image: UIImage = renderer.imageWithActions { context ->
                window.drawViewHierarchyInRect(bounds, afterScreenUpdates = true)
            }

            // Restore overlay window
            overlayWindow?.setHidden(wasHidden)

            // Save to temp directory
            val dir = NSTemporaryDirectory() + "snapbug-debug-feedback/"
            NSFileManager.defaultManager.createDirectoryAtPath(
                dir, withIntermediateDirectories = true, attributes = null, error = null
            )
            val filePath = "$dir$taskId.jpg"

            val jpegData = UIImageJPEGRepresentation(image, 0.85)
                ?: return null
            val success = NSFileManager.defaultManager.createFileAtPath(
                filePath,
                contents = jpegData,
                attributes = null,
            )

            if (success) filePath else null
        } catch (t: Throwable) {
            logError("ScreenshotCapture", "Failed to capture screenshot", t)
            overlayWindow?.setHidden(wasHidden)
            null
        }
    }

    private fun findAppWindow(overlayWindow: UIWindow?): UIWindow? {
        val scenes = UIApplication.sharedApplication.connectedScenes as? Set<*> ?: return null
        for (scene in scenes) {
            if (scene is UIWindowScene) {
                val windows = scene.windows as? List<*> ?: continue
                for (window in windows) {
                    // Skip our overlay window
                    if (window is UIWindow && window !== overlayWindow && !window.isHidden()) {
                        return window
                    }
                }
            }
        }
        return null
    }
}
