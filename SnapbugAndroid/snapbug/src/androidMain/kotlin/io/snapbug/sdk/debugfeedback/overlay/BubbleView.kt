package io.snapbug.sdk.debugfeedback.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.PathParser
import io.snapbug.tokens.SnapbugColors

/**
 * Custom View representing the floating debug bubble.
 *
 * Uses the Android View system (not Compose) because `TYPE_APPLICATION_OVERLAY`
 * windows don't reliably support Compose content.
 *
 * Idle appearance is the Snapbug brand: a Canvas-drawn bug glyph on the graphite
 * accent gradient (`accent` → `primaryContainer`, 135°), plus a small connection dot in
 * the top-right corner. During recording the bubble turns red and shows an
 * elapsed-time counter instead of the glyph.
 *
 * @param idleColor Bright end of the idle gradient (ARGB int). Defaults to the
 *   Flow `primaryContainer` tone.
 * @param idleEmoji Retained for API/config compatibility; the idle glyph is now
 *   drawn on Canvas, so this value is no longer rendered.
 */
class BubbleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val idleColor: Int = COLOR_IDLE_DEFAULT,
    @Suppress("unused") private val idleEmoji: String = EMOJI_BUG,
) : FrameLayout(context, attrs) {

    enum class State { IDLE, RECORDING }

    var state: State = State.IDLE
        set(value) {
            field = value
            updateAppearance()
        }

    var recordingSeconds: Int = 0
        set(value) {
            field = value
            if (state == State.RECORDING) {
                labelView.text = formatTime(value)
            }
        }

    /** Live connection status to the desktop daemon, shown as a corner dot. */
    var connectionDot: ConnectionDot = ConnectionDot.OFFLINE
        set(value) {
            field = value
            updateDot()
        }

    /** Сколько прогонов по своим отчётам ждут решения — красный бейдж слева внизу; 0 — скрыт. */
    var badgeCount: Int = 0
        set(value) {
            field = value
            badgeView.count = value
        }

    private val sizePx = dpToPx(BUBBLE_SIZE_DP)
    private val glyphView: BugGlyphView
    private val labelView: TextView
    private val dotView: View
    private val dotDrawable: GradientDrawable
    private val badgeView: CountBadge
    private val idleBackground: GradientDrawable
    private val recordingBackground: GradientDrawable
    private var pulseAnimator: ValueAnimator? = null

    init {
        // Flow accent gradient (135° ≈ top-left → bottom-right).
        idleBackground = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(ACCENT_GRADIENT_DARK, idleColor),
        ).apply { shape = GradientDrawable.OVAL }
        recordingBackground = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(COLOR_RECORDING)
        }
        background = idleBackground
        elevation = dpToPx(6).toFloat()

        glyphView = BugGlyphView(context)
        val glyphSize = dpToPx(GLYPH_SIZE_DP)
        addView(
            glyphView,
            LayoutParams(glyphSize, glyphSize).apply { gravity = Gravity.CENTER },
        )

        labelView = TextView(context).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
        addView(
            labelView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.CENTER
            },
        )

        dotDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor(connectionDot))
            setStroke(dpToPx(2), Color.WHITE)
        }
        dotView = View(context).apply {
            background = dotDrawable
            elevation = dpToPx(7).toFloat()
        }
        val dotSize = dpToPx(DOT_SIZE_DP)
        val dotLp = LayoutParams(dotSize, dotSize).apply {
            gravity = Gravity.TOP or Gravity.END
            marginEnd = dpToPx(2)
            topMargin = dpToPx(2)
        }
        addView(dotView, dotLp)

        badgeView = CountBadge(context)
        addView(
            badgeView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.START
            },
        )

        updateAppearance()
    }

    private fun updateDot() {
        dotDrawable.setColor(dotColor(connectionDot))
        dotView.invalidate()
    }

    private fun dotColor(dot: ConnectionDot): Int = when (dot) {
        ConnectionDot.CONNECTED -> COLOR_DOT_CONNECTED
        ConnectionDot.CONNECTING -> COLOR_DOT_CONNECTING
        ConnectionDot.OFFLINE -> COLOR_DOT_OFFLINE
        ConnectionDot.ERROR -> COLOR_DOT_ERROR
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val spec = MeasureSpec.makeMeasureSpec(sizePx, MeasureSpec.EXACTLY)
        super.onMeasure(spec, spec)
    }

    private fun updateAppearance() {
        when (state) {
            State.IDLE -> {
                stopPulse()
                background = idleBackground
                glyphView.visibility = View.VISIBLE
                labelView.visibility = View.GONE
            }
            State.RECORDING -> {
                background = recordingBackground
                glyphView.visibility = View.GONE
                labelView.visibility = View.VISIBLE
                labelView.text = formatTime(recordingSeconds)
                startPulse()
            }
        }
        invalidate()
    }

    private fun startPulse() {
        if (pulseAnimator != null) return
        pulseAnimator = ValueAnimator.ofFloat(1f, 0.7f).apply {
            duration = 800
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                alpha = animator.animatedValue as Float
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        alpha = 1f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopPulse()
    }

    private fun formatTime(seconds: Int): String {
        val m = seconds / 60
        val s = seconds % 60
        return "%d:%02d".format(m, s)
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density + 0.5f).toInt()

    /**
     * Draws the brand bug glyph (same 24-unit vector as the Recorder splash
     * icon) scaled to the view bounds and filled white for contrast against the
     * accent gradient.
     */
    private class BugGlyphView(context: Context) : View(context) {
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val bugPath: Path = PathParser.createPathFromPathData(BUG_ICON_PATH)

        override fun onDraw(canvas: Canvas) {
            val s = minOf(width, height) / GLYPH_VIEWPORT
            canvas.save()
            canvas.scale(s, s)
            canvas.drawPath(bugPath, glyphPaint)
            canvas.restore()
        }
    }

    companion object {
        const val BUBBLE_SIZE_DP = 56
        private const val GLYPH_SIZE_DP = 30
        private const val DOT_SIZE_DP = 14
        private const val GLYPH_VIEWPORT = 24f
        private const val EMOJI_BUG = "🐞" // bug emoji (legacy config default)

        // Material "bug_report" vector path (24×24 viewport), shared with the
        // Recorder splash bug icon so the brand glyph stays consistent.
        private const val BUG_ICON_PATH =
            "M20,8h-2.81c-0.45,-0.78 -1.07,-1.45 -1.82,-1.96L17,4.41 15.59,3l-2.17,2.17C12.96,5.06 " +
                "12.49,5 12,5c-0.49,0 -0.96,0.06 -1.41,0.17L8.41,3 7,4.41l1.62,1.63C7.88,6.55 7.26,7.22 " +
                "6.81,8H4v2h2.09c-0.05,0.33 -0.09,0.66 -0.09,1v1H4v2h2v1c0,0.34 0.04,0.67 0.09,1H4v2h2.81c1.04," +
                "1.79 2.97,3 5.19,3s4.15,-1.21 5.19,-3H20v-2h-2.09c0.05,-0.33 0.09,-0.66 0.09,-1v-1h2v-2h-2v-1c0," +
                "-0.34 -0.04,-0.67 -0.09,-1H20V8zM14,16h-4v-2h4v2zM14,12h-4v-2h4v2z"

        // Flow accent gradient endpoints (design tokens: accent dark →
        // primaryContainer bright, 135°).
        private val ACCENT_GRADIENT_DARK = SnapbugColors.accent.toArgb()
        private val COLOR_IDLE_DEFAULT = SnapbugColors.primaryContainer.toArgb()

        private val COLOR_RECORDING = 0xFFD32F2F.toInt() // red (semantic)

        // Unified status semantics for the corner connection dot (design tokens).
        private val COLOR_DOT_CONNECTED = SnapbugColors.statusConnected.toArgb()
        private val COLOR_DOT_CONNECTING = SnapbugColors.statusReconnecting.toArgb()
        private val COLOR_DOT_OFFLINE = 0xFF9E9E9E.toInt() // idle / offline grey (no token)
        private val COLOR_DOT_ERROR = SnapbugColors.statusDisconnected.toArgb()
    }
}
