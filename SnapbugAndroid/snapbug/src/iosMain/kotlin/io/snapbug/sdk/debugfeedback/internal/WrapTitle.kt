package io.snapbug.sdk.debugfeedback.internal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.NSLineBreakByWordWrapping
import platform.UIKit.UIButton
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UILabel
import platform.UIKit.accessibilityLabel

/**
 * Moves the button title into a wrapping label so long text spans several lines instead of
 * being cut with «…»; returns the button height that fits it at [width].
 */
@OptIn(ExperimentalForeignApi::class)
internal fun wrapTitle(button: UIButton, width: Double, minHeight: Double = 40.0): Double {
    val inset = 12.0
    val title = button.titleForState(UIControlStateNormal).orEmpty()
    val label = UILabel().apply {
        text = title
        button.titleLabel?.font?.let { font = it }
        button.titleColorForState(UIControlStateNormal)?.let { textColor = it }
        numberOfLines = 0
        lineBreakMode = NSLineBreakByWordWrapping
        userInteractionEnabled = false
    }
    button.setTitle(null, forState = UIControlStateNormal)
    val textHeight = label.sizeThatFits(CGSizeMake(width - 2 * inset, 10_000.0)).useContents { height }
    val height = maxOf(minHeight, textHeight + 16.0)
    label.setFrame(CGRectMake(inset, (height - textHeight) / 2, width - 2 * inset, textHeight))
    button.addSubview(label)
    // The plain title stays for VoiceOver.
    button.accessibilityLabel = title
    return height
}
