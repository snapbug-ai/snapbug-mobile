package io.snapbug.sdk.debugfeedback.overlay

/**
 * Крестик-мишень внизу экрана, пока пузырь тащат (SNA-268, вместо пункта меню «Закрыть»): общая
 * геометрия Android (`DismissTargetView`, dp) и iOS (`OverlayWindow`, pt).
 */
internal object BubbleDismissGeometry {
    /** Сторона окна мишени. */
    const val SIZE = 72

    /** Отступ мишени от нижнего края экрана. */
    const val BOTTOM_MARGIN = 56

    /** Радиус захвата вокруг центра мишени (см. [isOverDismissTarget]). */
    const val CAPTURE_RADIUS = 64
}

/**
 * Над крестиком ли пузырь: центр пузыря ([bubbleCenterX], [bubbleCenterY]) не дальше
 * [captureRadius] от центра крестика. Радиус захвата больше самого крестика — палец закрывает
 * мишень, попадать в неё пиксель в пиксель не нужно.
 */
internal fun isOverDismissTarget(
    bubbleCenterX: Float,
    bubbleCenterY: Float,
    targetCenterX: Float,
    targetCenterY: Float,
    captureRadius: Float,
): Boolean {
    val dx = bubbleCenterX - targetCenterX
    val dy = bubbleCenterY - targetCenterY
    return dx * dx + dy * dy <= captureRadius * captureRadius
}
