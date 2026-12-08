package io.snapbug.sdk.debugfeedback.shake

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import io.snapbug.reportcore.ShakeAlgorithm
import io.snapbug.reportcore.selectSampleTimestampNanos
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

/**
 * Акселерометр через [SensorManager]. Разрешения не требует: они нужны только
 * для частот выше 200 Гц (`HIGH_SAMPLING_RATE_SENSORS`), а мы берём
 * [SensorManager.SENSOR_DELAY_GAME] — 20 000 мкс, то есть 50 Гц.
 * [SensorManager.SENSOR_DELAY_UI] (66 667 мкс, ≈15 Гц) для детекции тряски мало:
 * рука трясётся с частотой 3–6 Гц и меняет направление каждые 80–160 мс, а на
 * 15 Гц на такую половину цикла приходится один-два сэмпла — детектор видит
 * случайную точку на склоне вместо экстремума и систематически недооценивает
 * магнитуду пика. 50 Гц ловит экстремум надёжно и всё ещё не греет батарею.
 *
 * Метка времени предпочитает `SensorEvent.timestamp` (см. [selectSampleTimestampNanos]),
 * а не [SystemClock.elapsedRealtimeNanos] в момент колбэка: последний берётся на
 * ДОСТАВКЕ, а не на сэмпле. [SensorManager.registerListener] здесь вызывается БЕЗ
 * [android.os.Handler] — трёхаргументная перегрузка доставляет колбэк на main Looper, а
 * не на отдельный поток сенсора, и main-поток может застрять (jank, GC, всплеск
 * рекомпозиции) на десятки миллисекунд между сэмплами — тогда несколько сэмплов 50 Гц
 * достаются очереди Looper'а разом, и метка "сейчас" на доставке склеивает
 * реально ~150 мс друг от друга пики в единицы микросекунд, а
 * [ShakeAlgorithm.MIN_PEAK_GAP_MS] отбрасывает второй как повтор первого. `onShake`
 * тем не менее обязан оставаться безопасным для вызова с main-потока и не блокировать его.
 */
internal actual class ShakeMonitor actual constructor(
    private val algorithm: ShakeAlgorithm,
    private val onShake: () -> Unit,
) : ShakeMonitorHandle {
    private val sensorManager: SensorManager?
        get() = SnapbugDebugFeedbackSdk.currentAppContext()
            ?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private var listener: SensorEventListener? = null

    /**
     * [SensorManager], на котором сейчас зарегистрирован [listener] — тот же
     * инстанс, на котором [stop] обязан вызвать [SensorManager.unregisterListener].
     * [sensorManager] — вычисляемое свойство, каждый раз заново резолвящее
     * [SnapbugDebugFeedbackSdk.currentAppContext]: полагаться, что оно к моменту
     * [stop] вернёт тот же менеджер, нельзя — если контекст SDK когда-нибудь
     * очистится между [start] и [stop], отписка молча не произойдёт и подписка
     * останется висеть.
     */
    private var activeManager: SensorManager? = null

    actual override fun isSupported(): Boolean =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    actual override fun start() {
        if (listener != null) return
        val manager = sensorManager ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return

        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                val fired = algorithm.feed(
                    x = event.values[0].toDouble(),
                    y = event.values[1].toDouble(),
                    z = event.values[2].toDouble(),
                    timestampNanos = selectSampleTimestampNanos(
                        eventTimestampNanos = event.timestamp,
                        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                    ),
                )
                if (fired) onShake()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        manager.registerListener(newListener, sensor, SensorManager.SENSOR_DELAY_GAME)
        listener = newListener
        activeManager = manager
    }

    actual override fun stop() {
        val current = listener ?: return
        listener = null
        activeManager?.unregisterListener(current)
        activeManager = null
        algorithm.reset()
    }
}
