package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.share_video_caption

/** Opens the system share sheet for a recorded video, over whatever is currently presented. */
fun shareFile(path: String) {
    MainScope().launch {
        val caption = getString(Res.string.share_video_caption)
        presentShareSheet(listOf(NSURL.fileURLWithPath(path), caption))
    }
}

@Composable
actual fun rememberShareText(): (text: String) -> Unit = remember { { text -> presentShareSheet(listOf(text)) } }

@OptIn(ExperimentalForeignApi::class)
private fun presentShareSheet(items: List<Any>) {
    var top: UIViewController? = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (top?.presentedViewController != null) top = top.presentedViewController
    val presenter = top ?: return
    val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
    // iPad requires an anchor for the popover.
    sheet.popoverPresentationController?.apply {
        sourceView = presenter.view
        sourceRect = presenter.view.bounds.useContents {
            CGRectMake(origin.x + size.width / 2, origin.y + size.height / 2, 0.0, 0.0)
        }
        permittedArrowDirections = 0uL
    }
    presenter.presentViewController(sheet, animated = true, completion = null)
}
