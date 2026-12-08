@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.Foundation.NSURL

actual class ShareManager {

    actual fun share(fileBytes: ByteArray, fileName: String, mimeType: String, text: String?) {
        val tempDir = NSTemporaryDirectory()
        val filePath = "$tempDir$fileName"
        val nsData = fileBytes.usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = fileBytes.size.toULong())
        }
        nsData.writeToFile(filePath, atomically = true)

        val fileUrl = NSURL.fileURLWithPath(filePath)
        val activityVC = UIActivityViewController(
            activityItems = listOfNotNull(fileUrl, text),
            applicationActivities = null,
        )

        val rootVC = UIApplication.sharedApplication.keyWindow?.rootViewController
        rootVC?.presentViewController(activityVC, animated = true, completion = null)
    }
}
