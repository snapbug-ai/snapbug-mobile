package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugColors

/**
 * An X target at the bottom of the screen while the bubble is dragged (SNA-268, replacing the
 * "Close" menu item): drop the bubble on it and the bubble is hidden. A plain View, like the
 * bubble itself: Compose is unreliable in `TYPE_APPLICATION_OVERLAY` windows. It takes no touches
 * (`FLAG_NOT_TOUCHABLE` on the window), it only displays; [highlighted] means the bubble is over it.
 */
internal class DismissTargetView(context: Context) : View(context) {

    var highlighted: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            animate().scaleX(if (value) HIGHLIGHT_SCALE else 1f).scaleY(if (value) HIGHLIGHT_SCALE else 1f)
                .setDuration(120).start()
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = COLOR_RING
    }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        // Room for the hover enlargement: the target's window does not grow with it.
        val r = minOf(width, height) / 2f / HIGHLIGHT_SCALE - ring.strokeWidth
        fill.color = if (highlighted) COLOR_ACTIVE else COLOR_IDLE
        canvas.drawCircle(cx, cy, r, fill)
        if (!highlighted) canvas.drawCircle(cx, cy, r, ring)
        val arm = r * 0.36f
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, cross)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, cross)
    }

    companion object {
        /** Side length of the target window. */
        const val SIZE_DP = BubbleDismissGeometry.SIZE

        /** The target's offset from the bottom edge of the screen. */
        const val BOTTOM_MARGIN_DP = BubbleDismissGeometry.BOTTOM_MARGIN

        /** Capture radius around the target's center (see [isOverDismissTarget]). */
        const val CAPTURE_RADIUS_DP = BubbleDismissGeometry.CAPTURE_RADIUS

        private const val HIGHLIGHT_SCALE = 1.2f

        // SDK graphite (design tokens): a calm circle while the bubble is far away; semantic
        // red when releasing would hide it.
        private val COLOR_IDLE = SnapbugColors.surfaceContainerHigh.copy(alpha = 0.92f).toArgb()
        private val COLOR_RING = SnapbugColors.outlineVariant.toArgb()
        private val COLOR_ACTIVE = SnapbugColors.error.toArgb()
    }
}
