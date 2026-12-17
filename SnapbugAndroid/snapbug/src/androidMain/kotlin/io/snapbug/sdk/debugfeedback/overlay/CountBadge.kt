package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView

/**
 * Messenger-style red counter: how many runs on the user's own reports are waiting for a decision
 * ([io.snapbug.sdk.debugfeedback.flow.FlowDecisions.pending]). For the overlay's View windows (bubble, menu);
 * Compose screens draw their own. 0 means hidden, above [MAX_SHOWN] shows "9+".
 */
internal class CountBadge(context: Context) : TextView(context) {
    init {
        val density = resources.displayMetrics.density
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(Color.WHITE)
        val sizePx = (SIZE_DP * density + 0.5f).toInt()
        minWidth = sizePx
        minHeight = sizePx
        val hPad = (4 * density + 0.5f).toInt()
        setPadding(hPad, 0, hPad, 0)
        background = GradientDrawable().apply {
            cornerRadius = sizePx / 2f
            setColor(COLOR_BADGE)
            setStroke((1.5f * density + 0.5f).toInt(), Color.WHITE)
        }
        elevation = 8 * density
        visibility = View.GONE
    }

    var count: Int = 0
        set(value) {
            field = value
            text = if (value > MAX_SHOWN) "$MAX_SHOWN+" else value.toString()
            visibility = if (value > 0) View.VISIBLE else View.GONE
        }

    companion object {
        const val SIZE_DP = 18
        private const val MAX_SHOWN = 9

        /** The same semantic red as recording: one "needs attention" signal. */
        const val COLOR_BADGE = 0xFFD32F2F.toInt()
    }
}
