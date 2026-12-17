package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm
import platform.CoreMotion.CMAccelerometerData
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents

/**
 * Accelerometer via [CMMotionManager]. No permission needed: `NSMotionUsageDescription`
 * is required for `CMMotionActivityManager` and the pedometer, but the raw accelerometer works without it.
 *
 * CoreMotion reports acceleration in **g**, not m/s², so before passing to
 * [ShakeAlgorithm] the values are multiplied by [ShakeAlgorithm.EARTH_G] — the algorithm expects
 * m/s² and divides back itself. The Y axis sign is inverted relative to Android, but
 * the algorithm only looks at the magnitude, so it doesn't matter.
 *
 * Updates arrive on the main queue: [ShakeAlgorithm] isn't thread-safe, and the whole reaction
 * to a shake has to be on main anyway (working with UIKit windows).
 *
 * The update closure is retained by [motionManager], which the monitor itself owns:
 * dropping the monitor without calling [stop] keeps it alive together with everything
 * `onShake` captured.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual class ShakeMonitor actual constructor(
    private val algorithm: ShakeAlgorithm,
    private val onShake: () -> Unit,
) : ShakeMonitorHandle {
    private val motionManager = CMMotionManager()
    private var running = false

    actual override fun isSupported(): Boolean = motionManager.accelerometerAvailable

    actual override fun start() {
        if (running) return
        if (!motionManager.accelerometerAvailable) return

        motionManager.accelerometerUpdateInterval = 1.0 / 60.0
        motionManager.startAccelerometerUpdatesToQueue(
            NSOperationQueue.mainQueue,
        ) { data: CMAccelerometerData?, _ ->
            val acceleration = data?.acceleration ?: return@startAccelerometerUpdatesToQueue
            val timestampNanos = ((data.timestamp) * 1_000_000_000.0).toLong()
            val fired = acceleration.useContents {
                algorithm.feed(
                    x = x * ShakeAlgorithm.EARTH_G,
                    y = y * ShakeAlgorithm.EARTH_G,
                    z = z * ShakeAlgorithm.EARTH_G,
                    timestampNanos = timestampNanos,
                )
            }
            if (fired) onShake()
        }
        running = true
    }

    actual override fun stop() {
        if (!running) return
        running = false
        motionManager.stopAccelerometerUpdates()
        algorithm.reset()
    }
}
