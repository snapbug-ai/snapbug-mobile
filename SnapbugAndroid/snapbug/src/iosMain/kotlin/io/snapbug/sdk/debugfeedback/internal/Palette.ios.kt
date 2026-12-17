package io.snapbug.sdk.debugfeedback.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugLightColors
import platform.UIKit.UIColor

/**
 * The generated design tokens, bridged to UIKit, so iOS controllers never carry hand-copied RGB
 * literals that drift from the tokens. iOS intentionally uses the light palette
 * (`SnapbugLightColors`), while Android uses the dark graphite one.
 */
internal fun argbToUIColor(argb: Int): UIColor {
    val a = ((argb shr 24) and 0xFF) / 255.0
    val r = ((argb shr 16) and 0xFF) / 255.0
    val g = ((argb shr 8) and 0xFF) / 255.0
    val b = (argb and 0xFF) / 255.0
    return UIColor.colorWithRed(r, green = g, blue = b, alpha = a)
}

private fun token(color: Color): UIColor = argbToUIColor(color.toArgb())

internal val SnapbugAccent: UIColor = token(SnapbugLightColors.accent)
internal val SnapbugAccentBright: UIColor = token(SnapbugLightColors.primaryContainer)
internal val SnapbugInk: UIColor = token(SnapbugLightColors.onSurface)
internal val SnapbugSurface: UIColor = token(SnapbugLightColors.surface)
internal val SnapbugCard: UIColor = token(SnapbugLightColors.surfaceContainer)

internal val SnapbugStatusConnected: UIColor = token(SnapbugLightColors.statusConnected)
internal val SnapbugStatusReconnecting: UIColor = token(SnapbugLightColors.statusReconnecting)
internal val SnapbugStatusDisconnected: UIColor = token(SnapbugLightColors.statusDisconnected)
internal val SnapbugStatusSent: UIColor = token(SnapbugLightColors.statusSent)
internal val SnapbugStatusSentContainer: UIColor = token(SnapbugLightColors.statusSentContainer)
internal val SnapbugStatusLocal: UIColor = token(SnapbugLightColors.statusLocal)
internal val SnapbugStatusLocalContainer: UIColor = token(SnapbugLightColors.statusLocalContainer)
internal val SnapbugError: UIColor = token(SnapbugLightColors.error)
