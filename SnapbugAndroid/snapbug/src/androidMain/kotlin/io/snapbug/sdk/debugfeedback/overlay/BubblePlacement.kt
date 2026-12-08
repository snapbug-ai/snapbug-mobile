package io.snapbug.sdk.debugfeedback.overlay

/** Положение окна кнопки в пикселях экрана: левый верхний угол (`LayoutParams.x/y`). */
internal data class BubblePosition(val x: Int, val y: Int)

/**
 * Куда поставить кнопку, когда экран сменил размер (поворот, складной экран, разделение окна).
 *
 * Координаты окна оверлея система при повороте не пересчитывает. Кнопка, прижатая к правому
 * краю в альбомной ориентации (x ≈ 2000 при ширине 2280), в портретной (ширина 1080) оставалась
 * за экраном, и вернуть её было нечем: шейк поднимал уже живой сервис и открывал меню рядом с
 * ней — тоже за краем.
 *
 * Сторона сохраняется: кнопка, стоявшая в правой половине прежнего экрана [oldWidth], встаёт к
 * правому краю нового, остальная остаётся на своём x, но не дальше края. По вертикали кнопка
 * только вводится в пределы [newHeight]. [margin] — отступ от края, как при прилипании кнопки
 * к краю после перетаскивания.
 *
 * Без Android-типов — проверяется хостовым тестом.
 */
internal fun bubblePositionAfterResize(
    current: BubblePosition,
    bubbleSize: Int,
    oldWidth: Int,
    newWidth: Int,
    newHeight: Int,
    margin: Int,
): BubblePosition {
    val maxX = (newWidth - bubbleSize - margin).coerceAtLeast(0)
    val maxY = (newHeight - bubbleSize).coerceAtLeast(0)
    val onRightHalf = current.x + bubbleSize / 2 >= oldWidth / 2
    val x = if (onRightHalf) maxX else current.x.coerceIn(0, maxX)
    return BubblePosition(x = x, y = current.y.coerceIn(0, maxY))
}
