package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.sdk.debugfeedback.internal.Strings

/**
 * What a shake offers before the report sheet, shared by Android and iOS. The screenshot is
 * taken before the chooser appears, so the chooser itself is never in the image.
 */
internal enum class ShakeChoice { SCREENSHOT, VIDEO, ISSUES }

/** Buttons of the chooser, top to bottom. */
internal fun shakeChoices(): List<ShakeChoice> = listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES)

internal fun ShakeChoice.label(): String = when (this) {
    ShakeChoice.SCREENSHOT -> Strings.chooserScreenshot
    ShakeChoice.VIDEO -> Strings.chooserVideo
    ShakeChoice.ISSUES -> Strings.chooserIssues
}

/**
 * Whether the screenshot captured for the chooser is still needed. Only Screenshot carries it on
 * to the report sheet; Video, Issues and dismissing the chooser (`null`) throw it away.
 */
internal fun keepsShakeScreenshot(choice: ShakeChoice?): Boolean = choice == ShakeChoice.SCREENSHOT
