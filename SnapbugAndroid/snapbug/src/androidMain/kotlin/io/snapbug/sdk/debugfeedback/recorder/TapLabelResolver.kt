package io.snapbug.sdk.debugfeedback.recorder

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup

/**
 * Подпись самого глубокого видимого View под точкой.
 *
 * Порядок: `contentDescription` → имя ресурса по id → имя класса.
 *
 * Текст View НЕ читается намеренно: подпись уезжает в багрепорт, а в списках
 * стоят имена клиентов, телефоны и суммы. Тот же контракт держат остальные два
 * пути — Compose-обёртка и UIKit-перехват; сторож — `TapLabelPrivacyTest`.
 *
 * Это путь для хостов на View. У Compose-хостов приоритет за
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
