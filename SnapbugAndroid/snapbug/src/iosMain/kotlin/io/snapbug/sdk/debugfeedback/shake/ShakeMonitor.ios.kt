package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm
import platform.CoreMotion.CMAccelerometerData
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents

/**
 * Акселерометр через [CMMotionManager]. Разрешения не требует: `NSMotionUsageDescription`
 * нужен для `CMMotionActivityManager` и шагомера, а сырой акселерометр отдаётся без него.
 *
 * CoreMotion возвращает ускорение в **g**, а не в м/с², поэтому перед передачей в
 * [ShakeAlgorithm] значения умножаются на [ShakeAlgorithm.EARTH_G] — алгоритм ждёт
 * м/с² и делит обратно сам. Знак оси Y инвертирован относительно Android, но
 * алгоритм смотрит только на магнитуду, так что это безразлично.
 *
 * Апдейты приходят на main queue: [ShakeAlgorithm] не потокобезопасен, а вся реакция
 * на шейк всё равно обязана быть на main (работа с UIKit-окнами).
 *
 * Замыкание апдейта удерживается [motionManager], которым владеет сам монитор:
 * уронить монитор, не вызвав [stop], — значит оставить его живым вместе со всем,
 * что захватил `onShake`.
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
