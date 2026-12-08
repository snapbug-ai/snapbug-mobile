package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Обёртка корня приложения: пишет тапы в таймлайн багрепорта.
 *
 * ```kotlin
 * SnapbugTimelineRoot {
 *     AppShellScreen(…)
 * }
 * ```
 *
 * События берутся в **Initial**-фазе и НЕ потребляются, поэтому на поведение
 * хоста обёртка не влияет: тап доезжает до кнопки как раньше. Подпись ищется в
 * [TapTargetRegistry] — там лежат только идентификаторы и роли, текста с экрана
 * в отчёт не попадает.
 *
 * `Box` + `pointerInput` + `DisposableEffect` монтируются ВСЕГДА, независимо от
 * того, включён ли таймлайн ([TimelineStore.isActive]) — намеренно: таймлайн
 * может быть сконфигурирован уже ПОСЛЕ того, как обёртка вошла в композицию, и
 * ждать перекомпозиции, чтобы начать работать, не нужно. Гейт по активности
 * стоит ниже по потоку, в [recordComposeTap]: пока таймлайн выключен, тап
 * долетает до обработчика и тут же отбрасывается, без записи и без стоимости
 * лишней композиции/декомпозиции обёртки.
 */
@Composable
public fun SnapbugTimelineRoot(content: @Composable () -> Unit) {
    val rootCoordinates = remember { RootCoordinatesHolder() }
    // Пока обёртка стоит, платформенные перехватчики тапов молчат — иначе один
    // тап у Compose-хоста запишется дважды.
    DisposableEffect(Unit) {
        TapTargetRegistry.setComposeRootActive(true)
        onDispose { TapTargetRegistry.setComposeRootActive(false) }
    }
    Box(
        modifier = Modifier
            .onGloballyPositioned { rootCoordinates.value = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        val change = event.changes.firstOrNull() ?: continue
                        val coordinates = rootCoordinates.value
                        // Позиция приходит в координатах этого узла, а цели
                        // регистрируются в координатах окна — переводим, иначе
                        // подпись промахивается на величину системных вставок.
                        // Обёрнуто в try/catch: LayoutCoordinates может успеть
                        // отсоединиться (isAttached == false) между чтением из
                        // холдера и вызовом — SDK не имеет права уронить хост
                        // или проглотить сам тап из-за сбоя своей бухгалтерии,
                        // только деградировать до менее точного события.
                        val window = try {
                            coordinates?.localToWindow(change.position) ?: change.position
                        } catch (_: Throwable) {
                            change.position
                        }
                        // Токен корня для TapTargetRegistry.labelAt — ОБЯЗАТЕЛЬНО
                        // findRootCoordinates(), а не сами coordinates: snapbugTap
                        // регистрирует цели под тем же вызовом на своей стороне
                        // (см. TapTargetRegistry, SnapbugTapModifier), и только
                        // так оба конца получают идентичный (`===`) токен для
                        // одного и того же окна. Если координаты ещё не
                        // доставлены (первый кадр) или сам вызов упал — root
                        // остаётся null, событие всё равно пишется, просто без
                        // подписи.
                        val root = try {
                            coordinates?.findRootCoordinates()
                        } catch (_: Throwable) {
                            null
                        }
                        recordComposeTap(windowX = window.x, windowY = window.y, root = root)
                    }
                }
            },
    ) {
        content()
    }
}

private class RootCoordinatesHolder {
    var value: LayoutCoordinates? = null
}

/**
 * Тело обработчика, вынесенное из композабла, чтобы его мог проверить тест.
 *
 * @param root Токен корня окна/дерева, в котором произошёл тап —
 * `coordinates.findRootCoordinates()` со стороны обёртки. `null`, если
 * координаты корня ещё не доставлены (например, самый первый кадр): событие
 * всё равно записывается, с координатами, но без подписи — искать цель без
 * токена нельзя, [TapTargetRegistry.labelAt] требует ненулевой корень.
 */
internal fun recordComposeTap(windowX: Float, windowY: Float, root: Any?) {
    if (!TimelineStore.isActive()) return
    val label = if (root == null) {
        null
    } else {
        try {
            TapTargetRegistry.labelAt(windowX, windowY, root)
        } catch (_: Throwable) {
            null
        }
    }
    TimelineStore.record { ts, screen ->
        TimelineEvent.Tap(
            tsMs = ts,
            screen = screen,
            x = windowX.toInt(),
            y = windowY.toInt(),
            target = label,
        )
    }
}
