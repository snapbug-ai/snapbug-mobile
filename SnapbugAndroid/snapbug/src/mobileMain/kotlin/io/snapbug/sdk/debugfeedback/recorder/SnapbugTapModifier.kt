package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag

/**
 * Помечает элемент как цель тапа для таймлайна багрепорта.
 *
 * ```kotlin
 * ShadcnButton(onClick = ::save, modifier = Modifier.snapbugTap("booking_save", role = "Button"))
 * ```
 *
 * [id] — стабильный идентификатор места, НЕ текст с экрана: подпись уезжает в
 * отчёт, а на экранах бывают имена клиентов и телефоны. Дополнительно ставится
 * [testTag], чтобы тот же идентификатор был виден UI-тестам.
 *
 * Модификатор не перехватывает нажатия и не меняет поведение элемента — он
 * только сообщает реестру свой прямоугольник и корень своего дерева
 * (`findRootCoordinates()`, см. [TapTargetRegistry]); тап ловит
 * `SnapbugTimelineRoot`.
 *
 * **Известное ограничение: устаревшие координаты под draw-only анимацией.**
 * Координаты обновляются в [onGloballyPositioned], а он срабатывает только на
 * проходах размещения (placement). Если элемент двигается ИСКЛЮЧИТЕЛЬНО через
 * `Modifier.graphicsLayer`/`Modifier.offset { }` от `Animatable`, не участвующей
 * в layout (частый случай press-фидбека, параллакса, кастомных переходов —
 * трансляция/масштаб без ремеряния), новый коллбэк не приходит, и реестр хранит
 * прямоугольник ДО начала анимации на всё её время. Тап, попавший в визуально
 * смещённый элемент во время такой анимации, может получить подпись не той
 * цели, что под пальцем. Это не баг доставки события — координаты тапа в
 * таймлайне всегда верны, ошибиться может только подпись, и только на время
 * такой анимации. Осознанно не чинится в этой задаче: единственный надёжный
 * фикс — гонять хит-тест по актуальной матрице трансформаций на каждый кадр,
 * что перевешивает стоимость дефекта (неверная ПОДПИСЬ одного события, не
 * поломанное поведение приложения).
 */
@Composable
public fun Modifier.snapbugTap(id: String, role: String? = null): Modifier {
    val key = remember { TapTargetRegistry.nextKey() }
    DisposableEffect(key) {
        onDispose { TapTargetRegistry.remove(key) }
    }
    return this
        .testTag(id)
        .onGloballyPositioned { coordinates ->
            TapTargetRegistry.update(
                key = key,
                id = id,
                role = role,
                bounds = coordinates.boundsInWindow(),
                root = coordinates.findRootCoordinates(),
            )
        }
}
