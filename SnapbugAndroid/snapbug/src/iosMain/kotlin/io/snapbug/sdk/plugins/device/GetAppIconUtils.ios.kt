package io.snapbug.sdk.plugins.device

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import platform.Foundation.NSBundle
import platform.Foundation.base64EncodedStringWithOptions
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation

actual fun getAppIconBase64(context: SnapbugContext): String? {
    return try {
        val iconName = primaryAppIconName() ?: return null
        val image = UIImage.imageNamed(iconName) ?: return null
        val pngData = UIImagePNGRepresentation(image) ?: return null
        // Raw PNG bytes as Base64 (no data: prefix, no line wrapping) — same contract as Android.
        pngData.base64EncodedStringWithOptions(0uL)
    } catch (t: Throwable) {
        SnapbugLogger.logError(
            text = "Error while getting app icon",
            throwable = t,
        )
        null
    }
}

/**
 * Resolves the last (highest-resolution) primary app icon file name from Info.plist.
 * Falls back through the iPad icon dictionary and the legacy top-level `CFBundleIconFiles`.
 */
private fun primaryAppIconName(): String? {
    val info = NSBundle.mainBundle.infoDictionary ?: return null

    fun iconFilesFrom(key: String): List<*>? {
        val icons = info[key] as? Map<*, *> ?: return null
        val primary = icons["CFBundlePrimaryIcon"] as? Map<*, *> ?: return null
        return primary["CFBundleIconFiles"] as? List<*>
    }

    val files = iconFilesFrom("CFBundleIcons")
        ?: iconFilesFrom("CFBundleIcons~ipad")
        ?: info["CFBundleIconFiles"] as? List<*>

    return files?.lastOrNull() as? String
}
