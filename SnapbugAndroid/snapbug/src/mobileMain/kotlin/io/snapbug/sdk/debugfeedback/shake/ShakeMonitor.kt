package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm

/**
 * Platform accelerometer subscription. Feeds samples to [ShakeAlgorithm] and calls `onShake` when
 * it detects a shake. No thresholds or windows here; all the logic is in [ShakeAlgorithm].
 * Actuals must feed samples from a single thread: [ShakeAlgorithm] isn't thread-safe.
 *
 * [start] and [stop] are idempotent.
 */
internal expect class ShakeMonitor(
    algorithm: ShakeAlgorithm,
    onShake: () -> Unit,
) : ShakeMonitorHandle {
    /**
     * `false` if the device has no accelerometer; then the feature isn't offered. On Android it's
     * also `false` while the SDK context isn't initialized; the two cases can't be told apart here.
     */
    override fun isSupported(): Boolean

    override fun start()

    override fun stop()
}

/**
 * What [ShakeController] needs from a monitor. [ShakeMonitor] is an `expect class` and can't be
 * replaced in tests, so the controller takes a factory returning this interface.
 */
internal interface ShakeMonitorHandle {
    fun isSupported(): Boolean
    fun start()
    fun stop()
}
