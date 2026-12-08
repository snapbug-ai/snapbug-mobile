package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugColors

/**
 * Крестик-мишень внизу экрана, пока пузырь тащат (SNA-268, вместо пункта меню «Закрыть»):
 * отпустил пузырь на нём — пузырь скрыт. Обычный View, как и сам пузырь: окна
 * `TYPE_APPLICATION_OVERLAY` Compose держат ненадёжно. Касаний не принимает
 * (`FLAG_NOT_TOUCHABLE` у окна) — только показывает, [highlighted] — пузырь над ним.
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
        // Запас под увеличение при наведении: окно мишени не растёт вместе с ней.
        val r = minOf(width, height) / 2f / HIGHLIGHT_SCALE - ring.strokeWidth
        fill.color = if (highlighted) COLOR_ACTIVE else COLOR_IDLE
        canvas.drawCircle(cx, cy, r, fill)
        if (!highlighted) canvas.drawCircle(cx, cy, r, ring)
        val arm = r * 0.36f
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, cross)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, cross)
    }

    companion object {
        /** Сторона окна мишени. */
        const val SIZE_DP = BubbleDismissGeometry.SIZE

        /** Отступ мишени от нижнего края экрана. */
        const val BOTTOM_MARGIN_DP = BubbleDismissGeometry.BOTTOM_MARGIN

        /** Радиус захвата вокруг центра мишени (см. [isOverDismissTarget]). */
        const val CAPTURE_RADIUS_DP = BubbleDismissGeometry.CAPTURE_RADIUS

        private const val HIGHLIGHT_SCALE = 1.2f

        // Графит SDK (design tokens): спокойный круг, пока пузырь далеко; семантический
        // красный, когда отпускание его скроет.
        private val COLOR_IDLE = SnapbugColors.surfaceContainerHigh.copy(alpha = 0.92f).toArgb()
        private val COLOR_RING = SnapbugColors.outlineVariant.toArgb()
        private val COLOR_ACTIVE = SnapbugColors.error.toArgb()
    }
}
