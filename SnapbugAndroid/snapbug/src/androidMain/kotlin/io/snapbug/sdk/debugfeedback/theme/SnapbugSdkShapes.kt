package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Flow radii (`flow/.../base.css`): xs 6, sm 9, md 12, lg 16, xl 22 (card).
 * [panel] keeps the pre-graphite name for the md radius (dialogs/menus/inputs).
 */
object SnapbugSdkRadii {
    val extraSmall: Dp = 6.dp
    val small: Dp = 9.dp
    val panel: Dp = 12.dp
    val large: Dp = 16.dp
    val card: Dp = 22.dp
}

/** Fully-rounded pill (buttons, chips/pills, tabs) — Flow `border-radius: 999px`. */
val SnapbugSdkPillShape: CornerBasedShape = RoundedCornerShape(50)

/**
 * Material3 [Shapes] mapped to the Flow radii; consumed by SnapbugSdkTheme.
 * extraLarge must stay a card radius, not the pill: Material3 AlertDialog and bottom sheets
 * take their container shape from it, and a pill turns a dialog into a clipped oval (SNA-80).
 */
val snapbugSdkShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(SnapbugSdkRadii.extraSmall),
    small = RoundedCornerShape(SnapbugSdkRadii.small),
    medium = RoundedCornerShape(SnapbugSdkRadii.panel),
    large = RoundedCornerShape(SnapbugSdkRadii.card),
    extraLarge = RoundedCornerShape(SnapbugSdkRadii.card),
)
