package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.pairing.LobbyPresence

/**
 * What a shake offers before the report sheet, shared by Android and iOS. The screenshot is
 * taken before the chooser appears, so the chooser itself is never in the image.
 */
internal enum class ShakeChoice { SCREENSHOT, VIDEO, ISSUES, CONNECT, ASK_AI }

/**
 * Buttons of the chooser, top to bottom. The full-width row under the tiles follows the report
 * sheet's links ([sheetLinks]): "Connect" while the phone is not connected to the desktop, so the
 * way in is on the first screen a shake opens, and "Ask AI" once it is (the desktop answers).
 * Screenshot stays first: without a desktop it is still one tap.
 */
internal fun shakeChoices(connected: Boolean): List<ShakeChoice> {
    val links = sheetLinks(connected)
    return listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES) + when {
        SheetLink.ASK_AI in links -> listOf(ShakeChoice.ASK_AI)
        SheetLink.CONNECT in links -> listOf(ShakeChoice.CONNECT)
        else -> emptyList()
    }
}

/** Choices shown as tiles; the rest ([ShakeChoice.CONNECT], [ShakeChoice.ASK_AI]) is the full-width row. */
internal val ShakeChoice.isTile: Boolean get() = this != ShakeChoice.CONNECT && this != ShakeChoice.ASK_AI

/**
 * Button label. "Connect" uses the same live wording as the report sheet's pill
 * ([connectLinkLabel]): with a project key it says where the connection is stuck.
 */
internal fun ShakeChoice.label(lobby: LobbyPresence? = null, manualPairing: Boolean = false): String = when (this) {
    ShakeChoice.SCREENSHOT -> Strings.chooserScreenshot
    ShakeChoice.VIDEO -> Strings.chooserVideo
    ShakeChoice.ISSUES -> Strings.chooserIssues
    ShakeChoice.CONNECT -> connectLinkLabel(lobby, manualPairing)
    ShakeChoice.ASK_AI -> Strings.menuAskAi
}

/**
 * Whether the chooser comes back once the chosen screen closes. Connect is a detour: after typing
 * the code or scanning the QR (or giving up) the user is back on the same chooser, now connected,
 * to go on with the screenshot, instead of shaking again.
 */
internal fun returnsToShakeChooser(choice: ShakeChoice?): Boolean = choice == ShakeChoice.CONNECT

/**
 * Whether the screenshot captured for the chooser is still needed. Screenshot carries it on to the
 * report sheet and Connect brings the chooser back with it ([returnsToShakeChooser]); Video, Issues,
 * Ask AI and dismissing the chooser (`null`) throw it away.
 */
internal fun keepsShakeScreenshot(choice: ShakeChoice?): Boolean =
    choice == ShakeChoice.SCREENSHOT || returnsToShakeChooser(choice)
