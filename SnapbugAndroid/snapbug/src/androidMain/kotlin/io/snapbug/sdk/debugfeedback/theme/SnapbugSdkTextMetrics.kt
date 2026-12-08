package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Flow text-style metrics (`design-tokens` `SnapbugTypeSpecs`: button/body/labelUpper).
 * Pure values (no font family) so they are host-testable; families are
 * applied in [snapbugSdkTypography].
 */
object SnapbugSdkTextMetrics {
    val buttonSize = 13.5.sp
    val buttonWeight = FontWeight.Medium
    val bodySize = 14.sp
    val bodyLineHeight = 21.7.sp
    val labelSize = 12.5.sp
    val labelWeight = FontWeight.Medium
}

/** Overlays Flow metrics onto the slots the overlay actually uses. */
fun Typography.withSnapbugMetrics(): Typography = copy(
    labelLarge = labelLarge.copy(
        fontSize = SnapbugSdkTextMetrics.buttonSize,
        fontWeight = SnapbugSdkTextMetrics.buttonWeight,
    ),
    labelMedium = labelMedium.copy(
        fontSize = SnapbugSdkTextMetrics.labelSize,
        fontWeight = SnapbugSdkTextMetrics.labelWeight,
    ),
    labelSmall = labelSmall.copy(
        fontSize = SnapbugSdkTextMetrics.labelSize,
        fontWeight = SnapbugSdkTextMetrics.labelWeight,
    ),
    bodyMedium = bodyMedium.copy(
        fontSize = SnapbugSdkTextMetrics.bodySize,
        lineHeight = SnapbugSdkTextMetrics.bodyLineHeight,
    ),
    bodySmall = bodySmall.copy(
        fontSize = SnapbugSdkTextMetrics.bodySize,
        lineHeight = SnapbugSdkTextMetrics.bodyLineHeight,
    ),
)
