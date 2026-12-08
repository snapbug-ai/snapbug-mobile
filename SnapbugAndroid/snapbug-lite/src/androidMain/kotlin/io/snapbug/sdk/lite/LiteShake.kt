package io.snapbug.sdk.lite

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import io.snapbug.reportcore.ShakeAlgorithm
import io.snapbug.reportcore.deviceShakeThresholdScale
import io.snapbug.reportcore.selectSampleTimestampNanos

/**
 * Accelerometer-driven shake detector for `snapbug-lite`. A minimal, self-contained twin of
 * `:snapbug`'s `ShakeMonitor.android.kt` — that class lives in `:snapbug`, which
 * `snapbug-lite` must never depend on (only its `-no-op` twin; see `LiteManifestGuardTest`), so
 * the small amount of `SensorManager` wiring is duplicated here rather than shared. The actual
 * detection math ([ShakeAlgorithm]), the tablet threshold scale ([deviceShakeThresholdScale])
 * and the sample-timestamp choice ([selectSampleTimestampNanos]) *are* shared — they already
 * live in `:report`, a real dependency of this module.
 *
 * Sensitivity is fixed at `ShakeSensitivity.MEDIUM`'s values (`debug-feedback`): `snapbug-lite`
 * has no settings UI to pick a level, and `LiteConfig` only exposes shake on/off.
 *
 * [start]/[stop] are driven by [LiteController]'s `Application.ActivityLifecycleCallbacks` —
 * one [LiteShake] instance tracks at most one active [SensorEventListener] at a time.
 */
internal class LiteShake(private val onShake: () -> Unit) {

    private val algorithm = ShakeAlgorithm(
        thresholdG = THRESHOLD_G,
        requiredPeaks = REQUIRED_PEAKS,
        thresholdScale = deviceShakeThresholdScale(),
    )
    private var listener: SensorEventListener? = null

    /** Same instance [stop] must unregister from — resolving `getSystemService` again at [stop]
     *  time could, in principle, return a different manager. */
    private var activeManager: SensorManager? = null

    fun start(context: Context) {
        if (listener != null) return
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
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

    fun stop() {
        val current = listener ?: return
        listener = null
        activeManager?.unregisterListener(current)
        activeManager = null
        algorithm.reset()
    }

    private companion object {
        /** `ShakeSensitivity.MEDIUM` in `debug-feedback`. */
        const val THRESHOLD_G = 2.2
        const val REQUIRED_PEAKS = 3
    }
}
