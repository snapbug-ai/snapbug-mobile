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
 * Accelerometer via [SensorManager]. Needs no permission: one is required only for rates above
 * 200 Hz (`HIGH_SAMPLING_RATE_SENSORS`), and we use [SensorManager.SENSOR_DELAY_GAME] (50 Hz).
 * [SensorManager.SENSOR_DELAY_UI] (≈15 Hz) is too slow for shake detection: a hand shakes at
 * 3–6 Hz and changes direction every 80–160 ms, so at 15 Hz a half cycle gets one or two samples
 * and the detector systematically underestimates the peak magnitude.
 *
 * The timestamp prefers `SensorEvent.timestamp` (see [selectSampleTimestampNanos]) over
 * [SystemClock.elapsedRealtimeNanos] at callback time, which is taken at delivery, not at
 * sampling. Without a Handler, [SensorManager.registerListener] delivers on the main Looper; when
 * the main thread stalls, several samples arrive at once, and delivery-time stamps would collapse
 * peaks ~150 ms apart so [ShakeAlgorithm.MIN_PEAK_GAP_MS] drops the second one. `onShake` must
 * stay safe to call from the main thread and must not block it.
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
     * The [SensorManager] [listener] is registered on, kept so [stop] unregisters from the same
     * instance: [sensorManager] re-resolves the SDK context every time, and if that context is
     * cleared between [start] and [stop] the unregister would silently not happen.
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
