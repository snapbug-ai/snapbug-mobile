package io.snapbug.sdk.debugfeedback.shake

/**
 * Насколько сильно нужно тряхнуть устройство, чтобы Snapbug поднял оверлей.
 *
 * [LOW] — самый требовательный: трясти надо заметно сильнее и дольше.
 * [HIGH] — самый отзывчивый, но чаще ловит бытовые толчки.
 *
 * Порог задаётся в g линейного (то есть за вычетом гравитации) ускорения,
 * [requiredPeaks] — сколько отдельных пиков должно уложиться в окно
 * [io.snapbug.reportcore.ShakeAlgorithm.WINDOW_MS].
 */
enum class ShakeSensitivity(
    internal val thresholdG: Double,
    internal val requiredPeaks: Int,
) {
    LOW(thresholdG = 2.9, requiredPeaks = 4),
    MEDIUM(thresholdG = 2.2, requiredPeaks = 3),
    HIGH(thresholdG = 1.6, requiredPeaks = 2),
}
