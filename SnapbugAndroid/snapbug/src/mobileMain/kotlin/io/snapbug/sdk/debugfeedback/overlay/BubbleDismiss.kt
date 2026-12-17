package io.snapbug.sdk.debugfeedback.overlay

/**
 * Dismiss target at the bottom of the screen while the bubble is dragged: shared geometry for
 * Android (`DismissTargetView`, dp) and iOS (`OverlayWindow`, pt).
 */
internal object BubbleDismissGeometry {
    const val SIZE = 72

    const val BOTTOM_MARGIN = 56

    const val CAPTURE_RADIUS = 64
}

/**
 * Whether the bubble is over the dismiss target: its center ([bubbleCenterX], [bubbleCenterY]) is
 * within [captureRadius] of the target center. The radius is larger than the target itself: the
 * finger covers it, so pixel-perfect aim isn't required.
 */
internal fun isOverDismissTarget(
    bubbleCenterX: Float,
    bubbleCenterY: Float,
    targetCenterX: Float,
    targetCenterY: Float,
    captureRadius: Float,
): Boolean {
    val dx = bubbleCenterX - targetCenterX
    val dy = bubbleCenterY - targetCenterY
    return dx * dx + dy * dy <= captureRadius * captureRadius
}
