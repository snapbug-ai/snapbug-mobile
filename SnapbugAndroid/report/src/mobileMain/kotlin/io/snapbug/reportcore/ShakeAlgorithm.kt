package io.snapbug.reportcore

import kotlin.math.sqrt

/**
 * Детектор встряхивания по потоку сэмплов акселерометра. Чистая математика:
 * ни одной платформенной зависимости, поэтому калибровка порогов проверяется
 * юнит-тестами без устройства.
 *
 * Как работает:
 * 1. Low-pass фильтр оценивает вектор гравитации, вычитание даёт линейное ускорение.
 * 2. Магнитуда линейного ускорения переводится в g.
 * 3. Пик — магнитуда выше порога, и с предыдущего пика прошло не меньше
 *    [MIN_PEAK_GAP_MS]: один толчок при 60 Гц даёт несколько сэмплов подряд
 *    выше порога, и считать их за несколько пиков нельзя.
 * 4. Шейк — `requiredPeaks` пиков в скользящем окне [WINDOW_MS].
 * 5. После срабатывания — глухота [DEBOUNCE_MS] и полный сброс буфера: иначе
 *    хвост той же тряски сработал бы второй раз.
 *
 * Почему тряска обязана менять направление: постоянное ускорение в одну
 * сторону — это НАКЛОН, и low-pass фильтр по построению впитывает его в оценку
 * гравитации. Так и должно быть: наклонённый на столе телефон не багрепорт.
 *
 * Класс НЕ потокобезопасен. Платформенные мониторы обязаны скармливать
 * сэмплы с одного потока (Android — main Looper, а не отдельный поток сенсора; iOS —
 * main queue).
 *
 * Пороги (`thresholdG`, `requiredPeaks`) задаются вызывающей стороной — класс
 * ничего не знает о калибровке по уровням чувствительности, та живёт у хоста
 * (например, `ShakeSensitivity` в debug-feedback).
 */
@InternalSnapbugApi
class ShakeAlgorithm(
    thresholdG: Double,
    private val requiredPeaks: Int,
    /** Множитель порога под устройство (например, планшет vs телефон). */
    thresholdScale: Double = 1.0,
) {

    private val thresholdG = thresholdG * thresholdScale

    private var gravityX = 0.0
    private var gravityY = 0.0
    private var gravityZ = 0.0
    private var gravityInitialised = false

    /** Времена пиков в миллисекундах, только внутри текущего окна. */
    private val peaks = ArrayDeque<Long>()

    /**
     * Время последнего пика, `null` — пиков ещё не было.
     *
     * Именно `Long?`, а НЕ `Long.MIN_VALUE`: `nowMs - Long.MIN_VALUE` переполняет
     * `Long` и заворачивается в отрицательное число, которое всегда меньше
     * [MIN_PEAK_GAP_MS] — то есть первый пик отбрасывался бы всегда, и детектор
     * не срабатывал бы ни разу за всё время жизни. Не «упрощать» обратно к
     * sentinel-значению.
     */
    private var lastPeakMs: Long? = null

    /** До какого времени срабатывания подавлены, `null` — подавления нет. */
    private var mutedUntilMs: Long? = null

    /**
     * Принимает один сэмпл акселерометра в м/с² (включая гравитацию).
     *
     * @return `true` ровно в тот сэмпл, на котором распознан шейк.
     */
    fun feed(x: Double, y: Double, z: Double, timestampNanos: Long): Boolean {
        val nowMs = timestampNanos / 1_000_000

        if (!gravityInitialised) {
            // Первый сэмпл целиком уходит в оценку гравитации: иначе фильтр
            // стартует с нуля и первые ~20 сэмплов выглядят как мощный рывок.
            gravityX = x
            gravityY = y
            gravityZ = z
            gravityInitialised = true
            return false
        }

        gravityX = GRAVITY_FILTER * gravityX + (1 - GRAVITY_FILTER) * x
        gravityY = GRAVITY_FILTER * gravityY + (1 - GRAVITY_FILTER) * y
        gravityZ = GRAVITY_FILTER * gravityZ + (1 - GRAVITY_FILTER) * z

        val linearX = x - gravityX
        val linearY = y - gravityY
        val linearZ = z - gravityZ
        val magnitudeG =
            sqrt(linearX * linearX + linearY * linearY + linearZ * linearZ) / EARTH_G

        val mutedUntil = mutedUntilMs
        if (mutedUntil != null && nowMs < mutedUntil) return false
        if (magnitudeG < thresholdG) return false

        val previousPeakMs = lastPeakMs
        if (previousPeakMs != null && nowMs - previousPeakMs < MIN_PEAK_GAP_MS) return false

        lastPeakMs = nowMs
        peaks.addLast(nowMs)
        while (peaks.isNotEmpty() && nowMs - peaks.first() > WINDOW_MS) {
            peaks.removeFirst()
        }

        if (peaks.size < requiredPeaks) return false

        mutedUntilMs = nowMs + DEBOUNCE_MS
        peaks.clear()
        lastPeakMs = null
        return true
    }

    /** Забывает накопленные пики. Вызывается при остановке монитора. */
    fun reset() {
        peaks.clear()
        lastPeakMs = null
        mutedUntilMs = null
        gravityInitialised = false
    }

    companion object {
        /** Скользящее окно, в которое должны уложиться все пики, мс. */
        const val WINDOW_MS = 1_000L

        /** Минимальный зазор между пиками, мс: один толчок = один пик. */
        const val MIN_PEAK_GAP_MS = 100L

        /** Глухота после срабатывания, мс. */
        const val DEBOUNCE_MS = 2_000L

        /** Коэффициент low-pass фильтра оценки гравитации. */
        const val GRAVITY_FILTER = 0.9

        /** м/с² в одном g. */
        const val EARTH_G = 9.81
    }
}
