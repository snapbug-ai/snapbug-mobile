package io.snapbug.sdk.debugfeedback.recorder

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup

/**
 * Label of the deepest visible View under the point.
 *
 * Order: `contentDescription` → resource name by id → class name.
 *
 * The View's text is deliberately NOT read: the label goes into the bug report, and lists
 * contain client names, phone numbers and amounts. The other two paths (the Compose wrapper
 * and the UIKit interception) keep the same contract; the guard is `TapLabelPrivacyTest`.
 *
 * This is the path for View-based hosts. For Compose hosts the priority goes to
 * `SnapbugTimelineRoot`.
 */
internal object TapLabelResolver {

    fun resolve(root: View, x: Float, y: Float): String? {
        val target = deepestVisibleAt(root, x.toInt(), y.toInt()) ?: return null
        return extractLabel(target)
    }

    private fun deepestVisibleAt(view: View, x: Int, y: Int): View? {
        if (!view.isShown) return null
        val loc = IntArray(2).also { view.getLocationOnScreen(it) }
        val vx = loc[0]
        val vy = loc[1]
        if (x < vx || y < vy || x > vx + view.width || y > vy + view.height) return null

        if (view is ViewGroup) {
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i) ?: continue
                val hit = deepestVisibleAt(child, x, y)
                if (hit != null) return hit
            }
        }
        return view
    }

    private fun extractLabel(view: View): String {
        view.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        if (view.id != View.NO_ID) {
            try {
                val name = view.resources.getResourceEntryName(view.id)
                if (!name.isNullOrBlank()) return name
            } catch (_: Resources.NotFoundException) {
                // fall through
            }
        }
        return view::class.java.simpleName
    }
}
