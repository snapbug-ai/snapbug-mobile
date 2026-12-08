package io.snapbug.sdk.debugfeedback.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugLightColors
import platform.UIKit.UIColor

/**
 * The generated design tokens, bridged to UIKit.
 *
 * `design-tokens/` is the single source of colour in this repo, but UIKit cannot consume the
 * Compose `Color` values directly, so every iOS controller used to carry its own hand-rounded
 * RGB literals. They had already drifted from the tokens (#D94545 vs #BA1A1A for the
 * disconnected state, #E8F5EE vs #E7F6ED for the sent badge) and from each other. Converting
 * here keeps one definition, and a token change propagates without grepping UIColor literals.
 *
 * Owner decision 2026-11-20: iOS is NOT redesigned together with Android/the inspector — it
 * intentionally stays on `SnapbugLightColors` (the previous light navy-green palette) until its
 * own redesign, while `SnapbugColors` itself moved to the dark graphite palette for Android.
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
