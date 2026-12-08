package io.snapbug.reportcore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Алгоритм — чистая математика над сэмплами, поэтому калибровка порогов
 * проверяется здесь, без устройства и без сенсора. Трассы синтетические:
 * каждый сэмпл задаётся вручную вместе со временем, так что окно, зазор
 * между пиками и глухота проверяются детерминированно.
 *
 * Пороги передаются напрямую (`thresholdG`, `requiredPeaks`) — класс больше
 * не знает про `ShakeSensitivity` (тот остаётся в debug-feedback, см.
 * `io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity`): значения LOW/MEDIUM/HIGH
 * просто подставлены литералами, сравнение самих уровней чувствительности
 * живёт рядом с enum в debug-feedback.
 *
 * ВАЖНО про знаки: магнитуда в трассе ЗНАКОВАЯ, и настоящая тряска её
 * чередует — рука разворачивается, ускорение меняет направление. Удерживать
 * ускорение в одну сторону физически означает НАКЛОН, а не тряску, и
 * low-pass фильтр совершенно правильно впитывает такую постоянную
 * составляющую в оценку гравитации. Трасса без смены знака проверяла бы
 * наклон и обязана не срабатывать.
 */
class ShakeAlgorithmTest {

    private val gravity = 9.81
    private val msToNanos = 1_000_000L

    // Литералы ShakeSensitivity.{LOW,MEDIUM,HIGH} из debug-feedback — алгоритм их
    // больше не знает, поэтому калибровка подставлена напрямую.
    private val mediumThresholdG = 2.2
    private val mediumRequiredPeaks = 3
    private val highThresholdG = 1.6
    private val highRequiredPeaks = 2
    private val lowThresholdG = 2.9
    private val lowRequiredPeaks = 4

    /** См. [TABLET_SHAKE_THRESHOLD_SCALE] в этом же модуле — ShakeDeviceScale.kt. */
    private val tabletShakeThresholdScale = 0.6

    private fun medium(thresholdScale: Double = 1.0) =
        ShakeAlgorithm(mediumThresholdG, mediumRequiredPeaks, thresholdScale)

    private fun high() = ShakeAlgorithm(highThresholdG, highRequiredPeaks)

    private fun low() = ShakeAlgorithm(lowThresholdG, lowRequiredPeaks)

    /**
     * Прогоняет трассу и возвращает, сколько раз алгоритм сказал «шейк».
     * Каждый элемент — (смещение от начала в мс, ЗНАКОВАЯ магнитуда линейного
     * ускорения в g). Ускорение подаётся по оси X, к оси Z добавлена
     * постоянная гравитация — так же, как её видит лежащий на спине телефон.
     */
    private fun run(
        algorithm: ShakeAlgorithm,
        trace: List<Pair<Long, Double>>,
    ): Int {
        var fires = 0
        trace.forEach { (atMs, magnitudeG) ->
            val fired = algorithm.feed(
                x = magnitudeG * gravity,
                y = 0.0,
                z = gravity,
                timestampNanos = atMs * msToNanos,
            )
            if (fired) fires++
        }
        return fires
    }

    /** Долгий покой, чтобы low-pass фильтр сошёлся на гравитации. */
    private fun settle(): List<Pair<Long, Double>> =
        (0..40).map { it * 16L to 0.0 }

    @Test
    fun `three reversals within the window fire once on MEDIUM`() {
        val algorithm = medium()
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
        )
        assertEquals(1, run(algorithm, trace))
    }

    @Test
    fun `walking does not fire`() {
        val algorithm = medium()
        // Ходьба: ~1.2 g со сменой направления каждые ~250 мс.
        // Ниже порога 2.2 g в принципе, сколько бы шагов ни сделали.
        val trace = settle() + (0 until 20).map { i ->
            (700L + i * 250L) to if (i % 2 == 0) 1.2 else -1.2
        }
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `single hard jolt does not fire`() {
        val algorithm = medium()
        // Телефон положили на стол: один сильный пик, продолжения нет.
        val trace = settle() + listOf(700L to 6.0)
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `peaks spread beyond the window do not accumulate`() {
        val algorithm = medium()
        // Три пика, но растянуты на 3 секунды — в окне 1000 мс их никогда не трое.
        val trace = settle() + listOf(
            700L to 3.0,
            1900L to -3.0,
            3100L to 3.0,
        )
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `one jolt oversampled counts as a single peak`() {
        val algorithm = medium()
        // Один толчок при 60 Гц даёт несколько сэмплов выше порога подряд, в ОДНУ
        // сторону (знак не меняется — направление то же). Это один пик, поэтому до
        // требуемых трёх дело не доходит.
        val trace = settle() + listOf(
            700L to 3.0,
            716L to 3.2,
            732L to 3.1,
            748L to 3.0,
        )
        assertEquals(0, run(algorithm, trace))
    }

    @Test
    fun `debounce suppresses an immediate second shake`() {
        val algorithm = medium()
        // Первая тройка срабатывает на 1000 мс. Вторая тройка целиком внутри
        // глухоты 2000 мс, поэтому второго срабатывания быть не должно.
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
            1200L to -3.0,
            1400L to 3.0,
            1600L to -3.0,
        )
        assertEquals(1, run(algorithm, trace))
    }

    @Test
    fun `shake after the debounce window fires again`() {
        val algorithm = medium()
        val trace = settle() + listOf(
            700L to 3.0,
            850L to -3.0,
            1000L to 3.0,
            // 3100 > 1000 + 2000 — глухота истекла.
            3100L to -3.0,
            3250L to 3.0,
            3400L to -3.0,
        )
        assertEquals(2, run(algorithm, trace))
    }

    @Test
    fun `tablet scale lets MEDIUM catch a shake a heavy iPad actually produces`() {
        // Пики ~1,5 g без гравитации — так трясётся iPad Pro 13 (см. deviceShakeThresholdScale
        // в debug-feedback's ShakeDeviceScale.kt).
        val trace = settle() + listOf(
            700L to 1.5,
            850L to -1.5,
            1000L to 1.5,
        )
        assertEquals(0, run(medium(), trace))
        assertEquals(1, run(medium(tabletShakeThresholdScale), trace))
    }

    @Test
    fun `HIGH fires on two softer peaks that MEDIUM ignores`() {
        val trace = settle() + listOf(
            700L to 1.9,
            850L to -1.9,
        )
        assertEquals(1, run(high(), trace))
        assertEquals(0, run(medium(), trace))
    }

    @Test
    fun `LOW needs four strong peaks`() {
        // 4.0 g, а не 3.2: фильтр съедает 10% ПЕРВОГО сэмпла после покоя, и при
        // 3.2 g первый пик выходит 2.88 g — чуть ниже порога LOW 2.9 g. Тест про
        // число пиков не должен зависеть от этого пограничного эффекта.
        val threePeaks = settle() + listOf(
            700L to 4.0,
            850L to -4.0,
            1000L to 4.0,
        )
        assertEquals(0, run(low(), threePeaks))

        val fourPeaks = settle() + listOf(
            700L to 4.0,
            850L to -4.0,
            1000L to 4.0,
            1150L to -4.0,
        )
        assertEquals(1, run(low(), fourPeaks))
    }

    @Test
    fun `reset clears accumulated peaks`() {
        val algorithm = medium()
        run(algorithm, settle() + listOf(700L to 3.0, 850L to -3.0))
        algorithm.reset()
        // Два пика накоплены до сброса; после него один пик не должен добрать до тройки.
        val fired = algorithm.feed(
            x = 3.0 * gravity,
            y = 0.0,
            z = gravity,
            timestampNanos = 1000L * msToNanos,
        )
        assertFalse(fired)
    }
}
