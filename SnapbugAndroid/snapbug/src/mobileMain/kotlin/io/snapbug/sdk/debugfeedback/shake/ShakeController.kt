package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm
import io.snapbug.reportcore.deviceShakeThresholdScale
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig

/**
 * Decides when the shake detector should run and holds its state.
 *
 * The monitor runs only when ALL of these hold:
 * - the SDK is enabled (`DebugFeedbackConfig.enabled`);
 * - the host allows shake (`DebugFeedbackConfig.shakeToOpen`) — the ceiling;
 * - the user hasn't turned off the toggle ([ShakePreference]);
 * - the host is in the foreground — listening in the background only drains the battery.
 *
 * Lives at SDK process level, NOT inside the overlay: on "Close" the overlay is destroyed together
 * with its service (Android) or window (iOS), and there'd be nothing left to listen from.
 *
 * Not thread-safe; meant for main-thread calls from Activity lifecycle callbacks (Android) and
 * NSNotificationCenter observers (iOS).
 */
internal class ShakeController(
    private val preference: ShakePreference = createShakePreference(),
    private val monitorFactory: (ShakeAlgorithm, () -> Unit) -> ShakeMonitorHandle =
        { algorithm, onShake -> ShakeMonitor(algorithm, onShake) },
) {
    private var config: DebugFeedbackConfig? = null
    private var onShake: (() -> Unit)? = null
    private var monitor: ShakeMonitorHandle? = null
    private var hostForeground = false

    /**
     * Sets the config and action. Called from SDK `init`/`start` and again from `updateConfig`.
     *
     * The monitor is recreated only when something the detector depends on changes: sensitivity is
     * a [ShakeAlgorithm] constructor argument and can't change on a live instance, otherwise the
     * accumulated peak buffer would be computed against two thresholds.
     *
     * A repeat with the same shake parameters does NOT touch the monitor. An Android host calls
     * `Snapbug.start()` from `onCreate`, and rotation recreates the Activity, so `init()` arrives in
     * the middle of the very shake that caused the rotation. Recreating the monitor would throw away
     * the collected peaks, and in apps with auto-rotate a shake would almost never register. The
     * action is always updated: the monitor calls it through the controller's [onShake] rather than
     * keeping its own copy.
     */
    fun configure(config: DebugFeedbackConfig, onShake: () -> Unit) {
        val previous = this.config
        this.config = config
        this.onShake = onShake
        if (previous == null || !previous.sameShakeSetup(config)) releaseMonitor()
        sync()
    }

    fun onHostForeground() {
        hostForeground = true
        sync()
    }

    fun onHostBackground() {
        hostForeground = false
        sync()
    }

    /** Whether to offer the toggle to the user at all. */
    fun isAvailable(): Boolean {
        val current = config ?: return false
        if (!current.enabled || !current.shakeToOpen) return false
        // A device without an accelerometer: the toggle would be a button to nowhere.
        return ensureMonitor()?.isSupported() ?: false
    }

    /**
     * Whether the monitor is listening right now, i.e. whether a shake would fire at this moment.
     * Unlike [isAvailable] (host config + sensor present), it accounts for LIVE state — the user
     * toggle and host foreground — the same conditions [shouldRun] uses to start/stop the monitor.
     */
    fun isArmed(): Boolean = shouldRun() && (ensureMonitor()?.isSupported() ?: false)

    fun isToggleEnabled(): Boolean = preference.isEnabled()

    /**
     * Whether a shake can bring back the hidden bubble: the host allows shake, the sensor exists and
     * the user hasn't turned the toggle off. While true, auto-start doesn't show the bubble — a shake
     * raises it. Foreground isn't considered (unlike [isArmed]): the question is "could it", not "is
     * it listening now", and it's asked from `onCreate` before the host has resumed.
     */
    fun canRaiseOverlay(): Boolean = isAvailable() && preference.isEnabled()

    fun setToggleEnabled(value: Boolean) {
        preference.setEnabled(value)
        sync()
    }

    fun shutdown() {
        releaseMonitor()
        config = null
        onShake = null
    }

    private fun shouldRun(): Boolean {
        val current = config ?: return false
        return current.enabled &&
            current.shakeToOpen &&
            preference.isEnabled() &&
            hostForeground
    }

    private fun sync() {
        if (shouldRun()) ensureMonitor()?.start() else monitor?.stop()
    }

    private fun ensureMonitor(): ShakeMonitorHandle? {
        monitor?.let { return it }
        val current = config ?: return null
        if (onShake == null) return null
        // Through the controller, not a captured lambda: `configure` with the same config keeps the
        // monitor alive, but the action must be fresh (it holds the host's current Activity).
        val sensitivity = current.shakeSensitivity
        val created = monitorFactory(
            ShakeAlgorithm(sensitivity.thresholdG, sensitivity.requiredPeaks, deviceShakeThresholdScale()),
        ) { onShake?.invoke() }
        monitor = created
        return created
    }

    /**
     * Whether everything the running monitor depends on is the same. Configs can't be compared whole:
     * [DebugFeedbackConfig] holds lambdas (`screenNameProvider`) the host recreates in every
     * `onCreate`, so such configs are never equal and the monitor would be recreated on every rotation.
     */
    private fun DebugFeedbackConfig.sameShakeSetup(other: DebugFeedbackConfig): Boolean =
        enabled == other.enabled &&
            shakeToOpen == other.shakeToOpen &&
            shakeSensitivity == other.shakeSensitivity

    private fun releaseMonitor() {
        monitor?.stop()
        monitor = null
    }
}
