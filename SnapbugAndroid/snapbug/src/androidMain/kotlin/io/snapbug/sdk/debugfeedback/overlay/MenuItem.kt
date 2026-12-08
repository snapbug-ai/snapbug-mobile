package io.snapbug.sdk.debugfeedback.overlay

import androidx.annotation.DrawableRes

/**
 * A single item in the bubble popup menu.
 *
 * @param key   Stable key used by [BubbleMenuView.updateItem] for dynamic updates.
 * @param iconRes Flow monochrome line icon (`snapbug_ic_*` vector drawable) shown
 *   before the label — tinted `textSecondary` by [BubbleMenuView] unless [iconTint] overrides it.
 * @param iconTint Optional per-item tint override (e.g. the record/stop dot, which stays the
 *   one semantic error-red signal regardless of the default monochrome tint).
 * @param label Text label of the menu item.
 * @param onClick Action invoked when the item is tapped.
 */
data class MenuItem(
    val key: String = "",
    @DrawableRes val iconRes: Int,
    val iconTint: Int? = null,
    val label: String,
    val onClick: () -> Unit,
)
