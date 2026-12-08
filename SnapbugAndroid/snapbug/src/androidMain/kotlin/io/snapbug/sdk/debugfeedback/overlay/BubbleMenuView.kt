package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import io.snapbug.tokens.SnapbugColors

/**
 * Data-driven popup menu that appears near the floating bubble.
 *
 * Instead of hardcoded buttons, items are set via [setItems] and can be
 * dynamically updated with [updateItem].
 *
 * Graphite language: monochrome line icons (`snapbug_ic_*` vector drawables), tinted
 * `textSecondary` by default — never colored emoji. The one exception is the record/stop
 * dot, which carries its own [MenuItem.iconTint] (the one semantic error-red signal).
 */
class BubbleMenuView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private class Row(val row: LinearLayout, val icon: ImageView, val label: TextView, val badge: CountBadge)

    private val rowsByKey = mutableMapOf<String, Row>()

    init {
        orientation = VERTICAL
        val paddingPx = dpToPx(8)
        setPadding(paddingPx, paddingPx, paddingPx, paddingPx)

        val bg = GradientDrawable().apply {
            setColor(COLOR_MENU_BG)
            cornerRadius = dpToPx(12).toFloat()
        }
        background = bg
        elevation = dpToPx(8).toFloat()
    }

    /**
     * Replaces all menu items. Each item gets a row; items with non-empty
     * [MenuItem.key] can later be updated via [updateItem].
     */
    fun setItems(items: List<MenuItem>) {
        removeAllViews()
        rowsByKey.clear()
        items.forEachIndexed { index, item ->
            val row = createRow(item)
            if (item.key.isNotEmpty()) {
                rowsByKey[item.key] = row
            }
            addView(row.row)
            if (index < items.lastIndex) {
                addView(createDivider())
            }
        }
    }

    /**
     * Updates a previously added item identified by [key].
     * Only changes the icon/text — the click handler and tint stay the same.
     */
    fun updateItem(key: String, iconRes: Int, label: String) {
        val row = rowsByKey[key] ?: return
        row.icon.setImageDrawable(ContextCompat.getDrawable(context, iconRes))
        row.label.text = label
    }

    /** Красный счётчик в конце строки [key] (как в мессенджерах); 0 — скрыт. */
    fun setItemBadge(key: String, count: Int) {
        rowsByKey[key]?.badge?.count = count
    }

    fun setItemVisible(key: String, visible: Boolean) {
        rowsByKey[key]?.row?.visibility = if (visible) VISIBLE else GONE
    }

    private fun createRow(item: MenuItem): Row {
        val iconView = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, item.iconRes))
            colorFilter = PorterDuffColorFilter(item.iconTint ?: COLOR_ICON_TINT, PorterDuff.Mode.SRC_IN)
        }
        val labelView = TextView(context).apply {
            text = item.label
            textSize = 15f
            setTextColor(COLOR_LABEL)
            typeface = Typeface.DEFAULT
        }
        val badgeView = CountBadge(context).apply { elevation = 0f }
        val iconSize = dpToPx(ICON_SIZE_DP)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val hPad = dpToPx(16)
            val vPad = dpToPx(12)
            setPadding(hPad, vPad, hPad, vPad)
            isClickable = true
            isFocusable = true
            setOnClickListener { item.onClick() }
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(iconView, LayoutParams(iconSize, iconSize))
            addView(
                labelView,
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dpToPx(ICON_LABEL_GAP_DP)
                },
            )
            addView(
                badgeView,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dpToPx(ICON_LABEL_GAP_DP)
                },
            )
        }
        return Row(row, iconView, labelView, badgeView)
    }

    private fun createDivider(): View {
        return View(context).apply {
            setBackgroundColor(COLOR_DIVIDER)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpToPx(1)).apply {
                setMargins(dpToPx(8), 0, dpToPx(8), 0)
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val ICON_SIZE_DP = 20
        private const val ICON_LABEL_GAP_DP = 12

        // Dark graphite menu surface at ~90% alpha (0xE6), so the item icons/text/dividers
        // read. Flow lekala: `surfaceContainer` (the popover role).
        private val COLOR_MENU_BG =
            (0xE6000000.toInt()) or (SnapbugColors.surfaceContainer.toArgb() and 0x00FFFFFF)
        private val COLOR_ICON_TINT = SnapbugColors.textSecondary.toArgb()
        private val COLOR_LABEL = SnapbugColors.onSurface.toArgb()
        private const val COLOR_DIVIDER = 0x33FFFFFF // white 20% alpha (semantic divider)
    }
}
