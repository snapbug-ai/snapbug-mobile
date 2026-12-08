package io.snapbug.annotation

/**
 * Номер отметки — позиция в списке скриншота + 1: тот же «#N», что в списке аннотаций, и тот
 * же индекс, что в `ann_<скриншот>_<индекс>` манифеста. Кружок с номером есть только у
 * стрелок и рамок; у остальных типов номер занят, но не рисуется.
 */
fun markNumberAt(annotations: List<Annotation>, index: Int): Int? =
    annotations.getOrNull(index)
        ?.takeIf { it is Annotation.Arrow || it is Annotation.Rect }
        ?.let { index + 1 }

/** Где рисовать кружок (пиксели картинки): хвост стрелки — голова указывает на баг; угол рамки. */
fun markBadgeAnchor(annotation: Annotation): Pair<Float, Float>? = when (annotation) {
    is Annotation.Arrow -> annotation.fromX to annotation.fromY
    is Annotation.Rect -> annotation.x to annotation.y
    else -> null
}

/** Радиус кружка с номером в долях большей стороны картинки (рендереры всех платформ). */
const val BADGE_RADIUS_RATIO = 0.022f

/**
 * Тот же номер для тех, кто знает отметку только по имени типа в манифесте / `task.json`
 * (`arrow`, `rect`, …): демон, Jira, промпт. Номер = позиция в списке + 1, кружок — только у
 * стрелок и рамок.
 */
fun isNumberedMarkType(type: String): Boolean = type.lowercase().let { it == "arrow" || it == "rect" }

/**
 * Якорь кружка по геометрии манифеста: хвост стрелки (`from`), верхний левый угол рамки.
 * Рамку из инспектора могли тянуть справа налево — поэтому min, как у [Annotation.Rect] (x, y).
 */
fun markBadgeAnchor(type: String, fromX: Float, fromY: Float, toX: Float, toY: Float): Pair<Float, Float>? =
    when (type.lowercase()) {
        "arrow" -> fromX to fromY
        "rect" -> minOf(fromX, toX) to minOf(fromY, toY)
        else -> null
    }

/** Цвет кружка: цвет стрелки, у рамки и у стрелки без цвета — красный по умолчанию. */
fun markBadgeFillArgb(annotation: Annotation): Int =
    (annotation as? Annotation.Arrow)?.colorArgb?.takeIf { it != 0 } ?: BADGE_DEFAULT_FILL

const val BADGE_DEFAULT_FILL: Int = 0xFFFF0000.toInt()
const val BADGE_DIGIT_LIGHT: Int = 0xFFFFFFFF.toInt()
const val BADGE_DIGIT_DARK: Int = 0xFF1A1A1A.toInt()

/** Порог яркости заливки, выше которого белая цифра не читается (белый, жёлтый, оранжевый). */
const val BADGE_LIGHT_FILL_LUMINANCE = 0.6f

/** Воспринимаемая яркость цвета ARGB, 0..1 (веса Rec. 601, без гамма-линеаризации). */
fun perceivedLuminance(argb: Int): Float {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
}

/** Цвет цифры на кружке с заливкой [fillArgb]: тёмная на светлом, белая на остальном. */
fun badgeDigitArgb(fillArgb: Int): Int =
    if (perceivedLuminance(fillArgb) > BADGE_LIGHT_FILL_LUMINANCE) BADGE_DIGIT_DARK else BADGE_DIGIT_LIGHT
