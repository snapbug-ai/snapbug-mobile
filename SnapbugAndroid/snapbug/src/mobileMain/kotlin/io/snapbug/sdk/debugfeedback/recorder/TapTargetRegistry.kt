package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Прямоугольники кликабельных целей, зарегистрированные [snapbugTap].
 *
 * Хит-тестить дерево семантики Compose в рантайме нечем: `SemanticsOwner`
 * достаётся только через internal-`Owner`, а лезть туда рефлексией спека
 * запретила. Поэтому цель регистрирует себя сама, а обёртка корня ищет её
 * здесь по координатам.
 *
 * Подпись собирается ТОЛЬКО из идентификатора и роли. Текста с экрана здесь
 * нет и быть не может — регистрирующая сторона его не передаёт.
 *
 * **Скоуп координат ([root]).** `boundsInWindow()` — координаты относительно
 * хостящего окна, а не относительно приложения в целом. `Dialog`, `Popup` и
 * любой второй `AndroidComposeView` — это ОТДЕЛЬНОЕ окно со своим origin.
 * Реестр один на процесс, поэтому без метки корня цель во всплывающем окне
 * неотличима по координатам от цели на основном экране: пока открыт
 * non-modal `Popup` (dropdown/меню/тултип), его цели лежат в реестре с
 * координатами всплывающего окна, и тап в ОСНОВНОМ окне с совпадающими
 * координатами получит подпись из попапа. Поэтому каждая цель хранит токен
 * корня — идентичность (`===`), а не значение: composition-local тут не
 * подходит, `Dialog`/`Popup` наследуют CompositionLocal от родителя, а
 * identity корневого layout — нет. [labelAt] сопоставляет только цели с тем
 * же токеном, что и точка тапа. Обёртка корня (`SnapbugTimelineRoot`, задача
 * 4) передаёт `findRootCoordinates()` своего собственного дерева — так тап
 * в основном окне никогда не подберёт цель из чужого попапа/диалога.
 */
internal object TapTargetRegistry : SynchronizedObject() {

    private class Target(val id: String, val role: String?, val bounds: Rect, val root: Any)

    private val targets = mutableMapOf<Long, Target>()
    private var keySeq = 0L
    private var composeRootActive = false

    fun nextKey(): Long = synchronized(this) { ++keySeq }

    /**
     * Стоит ли у хоста обёртка `SnapbugTimelineRoot`. Платформенные
     * перехватчики (UIKit-жест на iOS) при поднятом флаге молчат, иначе один
     * тап запишется дважды — и обёрткой, и жестом.
     */
    fun setComposeRootActive(active: Boolean) {
        synchronized(this) { composeRootActive = active }
    }

    fun isComposeRootActive(): Boolean = synchronized(this) { composeRootActive }

    /**
     * @param root Идентичность окна/дерева, которому принадлежат [bounds] —
     * `snapbugTap` передаёт `coordinates.findRootCoordinates()`. Используется
     * только через `===` в [labelAt], значение не читается и не хранится ради
     * содержимого.
     */
    fun update(key: Long, id: String, role: String?, bounds: Rect, root: Any) {
        synchronized(this) { targets[key] = Target(id = id, role = role, bounds = bounds, root = root) }
    }

    fun remove(key: Long) {
        synchronized(this) { targets.remove(key) }
    }

    fun clear() {
        synchronized(this) {
            targets.clear()
            keySeq = 0L
            composeRootActive = false
        }
    }

    /**
     * Подпись самой мелкой цели, накрывающей точку — мелкая вложена в крупную,
     * значит она и есть то, куда человек целился. `null`, если целей нет.
     *
     * @param root Идентичность окна/дерева, в котором произошёл тап (то же,
     * что обёртка передавала бы в [update] для целей этого дерева). Цели с
     * ДРУГИМ токеном корня (другое окно — диалог, попап) в сопоставлении не
     * участвуют, даже если их координаты численно совпадают.
     */
    fun labelAt(x: Float, y: Float, root: Any): String? {
        val hit = synchronized(this) {
            targets.values
                .filter { it.root === root && it.bounds.contains(Offset(x, y)) }
                .minByOrNull { it.bounds.width * it.bounds.height }
        } ?: return null
        return hit.id.takeIf { it.isNotBlank() } ?: hit.role?.takeIf { it.isNotBlank() }
    }
}
