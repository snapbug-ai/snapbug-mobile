package io.snapbug.sdk.debugfeedback.overlay

/** Position of the button window in screen pixels: the top-left corner (`LayoutParams.x/y`). */
internal data class BubblePosition(val x: Int, val y: Int)

/**
 * Where to put the button when the screen changes size (rotation, foldable, split screen).
 *
 * The system does not recompute overlay window coordinates on rotation, so a button pinned to the
 * right edge in landscape would end up off-screen in portrait, with no way to bring it back.
 *
 * The side is preserved: a button that sat in the right half of the previous screen [oldWidth] snaps to
 * the right edge of the new one; otherwise it keeps its x, but no further than the edge. Vertically the button
 * is only clamped into [newHeight]. [margin] is the inset from the edge, as when the button
 * snaps to the edge after dragging.
 *
 * No Android types, so it is covered by a host test.
 */
internal fun bubblePositionAfterResize(
    current: BubblePosition,
    bubbleSize: Int,
    oldWidth: Int,
    newWidth: Int,
    newHeight: Int,
    margin: Int,
): BubblePosition {
    val maxX = (newWidth - bubbleSize - margin).coerceAtLeast(0)
    val maxY = (newHeight - bubbleSize).coerceAtLeast(0)
    val onRightHalf = current.x + bubbleSize / 2 >= oldWidth / 2
    val x = if (onRightHalf) maxX else current.x.coerceIn(0, maxX)
    return BubblePosition(x = x, y = current.y.coerceIn(0, maxY))
}
