package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The controller is where three conditions meet: host config, the persisted toggle and foreground
 * state. The monitor comes from a factory, so the test touches neither the sensor nor the platform.
 */
class ShakeControllerTest {

    /**
     * Start/stop counter instead of a real monitor. [ShakeMonitor] is an expect class and can't be
     * substituted, so the controller takes a factory and the test counts calls through a wrapper.
     */
    private class Recorder {
        var starts = 0
        var stops = 0
        val running: Boolean get() = starts > stops
    }

    private fun controller(
        recorder: Recorder,
        preference: ShakePreference = InMemoryShakePreference(),
        onMonitorCreated: (FakeShakeMonitor) -> Unit = {},
    ): ShakeController = ShakeController(
        preference = preference,
        monitorFactory = { algorithm, onShake ->
            FakeShakeMonitor(recorder, algorithm, onShake).also(onMonitorCreated)
        },
    )

    /**
     * The guards mirror the real [ShakeMonitor] (`if (listener != null) return` on Android,
     * `if (running) return` on iOS): idempotency is a property of the monitor, not the controller,
     * and a fake without it would lie about the number of starts.
     *
     * IMPORTANT: [started] is per INSTANCE, not on the shared [Recorder], just like the real
     * monitor. That's what keeps `repeated foreground does not stack starts` meaningful: if the
     * shared Recorder decided, then with caching broken in `ensureMonitor()` each NEW fake would see
     * `running == true` from the previous one, do nothing, `starts` would stay 1, and the test would
     * pass while hiding a sensor listener leak on every `onHostForeground()`.
     */
    private class FakeShakeMonitor(
        private val recorder: Recorder,
        /** What the factory actually passed; used by tests of the end-to-end config -> algorithm ->
         * action path, not just start/stop. */
        val algorithm: ShakeAlgorithm,
        val onShake: () -> Unit,
    ) : ShakeMonitorHandle {
        private var started = false
        override fun isSupported() = true
        override fun start() {
            if (started) return
            started = true
            recorder.starts++
        }
        override fun stop() {
            if (!started) return
            started = false
            recorder.stops++
        }
    }

    /**
     * Feeds the algorithm a synthetic shake of the given magnitude: a settle phase (lets the
     * low-pass filter converge on gravity), then two alternating peaks. Only checks that the
     * configured sensitivity reached the algorithm built by the controller's factory; threshold
     * calibration is covered by ShakeAlgorithmTest.
     */
    private fun feedShake(algorithm: ShakeAlgorithm, magnitudeG: Double): Boolean {
        val gravity = 9.81
        val msToNanos = 1_000_000L
        for (i in 0..40) {
            algorithm.feed(x = 0.0, y = 0.0, z = gravity, timestampNanos = i * 16L * msToNanos)
        }
        var fired = false
        listOf(700L to magnitudeG, 850L to -magnitudeG).forEach { (atMs, g) ->
            if (algorithm.feed(x = g * gravity, y = 0.0, z = gravity, timestampNanos = atMs * msToNanos)) {
                fired = true
            }
        }
        return fired
    }

    private val enabledConfig = DebugFeedbackConfig(enabled = true, shakeToOpen = true)

    @Test
    fun `monitor does not run until the host is in the foreground`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        assertFalse(recorder.running)

        controller.onHostForeground()
        assertTrue(recorder.running)
    }

    @Test
    fun `monitor stops when the host goes to the background`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        controller.onHostBackground()
        assertFalse(recorder.running)
    }

    @Test
    fun `host config off keeps the monitor down even in the foreground`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(DebugFeedbackConfig(enabled = true, shakeToOpen = false)) {}
        controller.onHostForeground()
        assertFalse(recorder.running)
    }

    @Test
    fun `sdk disabled keeps the monitor down`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(DebugFeedbackConfig(enabled = false, shakeToOpen = true)) {}
        controller.onHostForeground()
        assertFalse(recorder.running)
    }

    @Test
    fun `user toggle off stops a running monitor`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        assertTrue(recorder.running)

        controller.setToggleEnabled(false)
        assertFalse(recorder.running)
    }

    @Test
    fun `user toggle back on restarts the monitor while in the foreground`() {
        val recorder = Recorder()
        val controller = controller(recorder, InMemoryShakePreference(initial = false))
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        assertFalse(recorder.running)

        controller.setToggleEnabled(true)
        assertTrue(recorder.running)
    }

    @Test
    fun `toggle is unavailable when the host config forbids shake`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(DebugFeedbackConfig(enabled = true, shakeToOpen = false)) {}
        assertFalse(controller.isAvailable())
    }

    @Test
    fun `toggle is available when the host config allows shake`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        assertTrue(controller.isAvailable())
    }

    @Test
    fun `shake can raise the overlay before the host is in the foreground`() {
        val controller = controller(Recorder())
        controller.configure(enabledConfig) {}
        assertTrue(controller.canRaiseOverlay())
    }

    @Test
    fun `shake cannot raise the overlay when the host config forbids it`() {
        val controller = controller(Recorder())
        controller.configure(DebugFeedbackConfig(enabled = true, shakeToOpen = false)) {}
        assertFalse(controller.canRaiseOverlay())
    }

    @Test
    fun `shake cannot raise the overlay when the user turned the toggle off`() {
        val controller = controller(Recorder(), preference = InMemoryShakePreference(initial = false))
        controller.configure(enabledConfig) {}
        assertFalse(controller.canRaiseOverlay())
    }

    @Test
    fun `repeated foreground does not stack starts`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        controller.onHostForeground()
        controller.onHostForeground()
        assertEquals(1, recorder.starts)
    }

    @Test
    fun `reconfiguring with a new sensitivity rebuilds the monitor`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        assertEquals(1, recorder.starts)

        controller.configure(
            enabledConfig.copy(shakeSensitivity = ShakeSensitivity.HIGH),
        ) {}
        // Old monitor stopped, new one started: the threshold is set by the algorithm's
        // constructor and can't be changed on a live instance.
        assertEquals(1, recorder.stops)
        assertEquals(2, recorder.starts)
    }

    @Test
    fun `reconfiguring with the same shake setup keeps the running monitor`() {
        // An Android host calls Snapbug.start() from onCreate, so a rotation caused by the shake
        // itself triggers a repeated configure mid-gesture. The config is NOT equal to the previous
        // one: the host recreates the screenNameProvider lambda.
        val recorder = Recorder()
        val created = mutableListOf<FakeShakeMonitor>()
        val controller = controller(recorder, onMonitorCreated = { created += it })
        controller.configure(enabledConfig.copy(screenNameProvider = { "Before" })) {}
        controller.onHostForeground()

        controller.configure(enabledConfig.copy(screenNameProvider = { "After" })) {}

        assertEquals(1, created.size, "монитор пересоздан — набранные пики потеряны")
        assertEquals(1, recorder.starts)
        assertEquals(0, recorder.stops)
    }

    @Test
    fun `peaks gathered before a same-setup reconfigure still complete the shake`() {
        val recorder = Recorder()
        var created: FakeShakeMonitor? = null
        val controller = controller(recorder, onMonitorCreated = { created = it })
        controller.configure(enabledConfig.copy(shakeSensitivity = ShakeSensitivity.HIGH)) {}
        controller.onHostForeground()
        val algorithm = requireNotNull(created).algorithm
        val gravity = 9.81
        val msToNanos = 1_000_000L
        for (i in 0..40) {
            algorithm.feed(x = 0.0, y = 0.0, z = gravity, timestampNanos = i * 16L * msToNanos)
        }
        // First peak before the rotation, second after the repeated configure. HIGH needs two
        // peaks within a second: it can only fire if the buffer survived configure.
        assertFalse(algorithm.feed(x = 2.0 * gravity, y = 0.0, z = gravity, timestampNanos = 700L * msToNanos))

        controller.configure(enabledConfig.copy(shakeSensitivity = ShakeSensitivity.HIGH)) {}

        val current = requireNotNull(created).algorithm
        assertTrue(current.feed(x = -2.0 * gravity, y = 0.0, z = gravity, timestampNanos = 850L * msToNanos))
    }

    @Test
    fun `a kept monitor calls the action from the latest configure`() {
        // The action holds the host's current Activity; after a rotation the old one would point
        // at a destroyed Activity.
        val recorder = Recorder()
        var created: FakeShakeMonitor? = null
        val controller = controller(recorder, onMonitorCreated = { created = it })
        var oldCalls = 0
        var newCalls = 0
        controller.configure(enabledConfig) { oldCalls++ }
        controller.onHostForeground()

        controller.configure(enabledConfig) { newCalls++ }
        requireNotNull(created).onShake()

        assertEquals(0, oldCalls)
        assertEquals(1, newCalls)
    }

    @Test
    fun `turning shake off in a reconfigure still stops the monitor`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()

        controller.configure(enabledConfig.copy(shakeToOpen = false)) {}

        assertFalse(recorder.running)
    }

    @Test
    fun `shutdown stops the monitor`() {
        val recorder = Recorder()
        val controller = controller(recorder)
        controller.configure(enabledConfig) {}
        controller.onHostForeground()
        controller.shutdown()
        assertFalse(recorder.running)
    }

    @Test
    fun `config defaults enable shake at medium sensitivity`() {
        val config = DebugFeedbackConfig()
        assertTrue(config.shakeToOpen)
        assertEquals(ShakeSensitivity.MEDIUM, config.shakeSensitivity)
    }

    @Test
    fun `the algorithm built for the monitor carries the configured sensitivity`() {
        val recorder = Recorder()
        var created: FakeShakeMonitor? = null
        val controller = controller(recorder, onMonitorCreated = { created = it })
        controller.configure(enabledConfig.copy(shakeSensitivity = ShakeSensitivity.HIGH)) {}
        controller.onHostForeground()

        // 2.0g crosses HIGH's 1.6g threshold but not MEDIUM's 2.2g or LOW's 2.9g —
        // this trace fires ONLY if the algorithm handed to the monitor was actually
        // built with the sensitivity the controller was configured with.
        assertTrue(feedShake(requireNotNull(created).algorithm, magnitudeG = 2.0))
    }

    @Test
    fun `a detected shake reaches the action the controller was configured with`() {
        val recorder = Recorder()
        var created: FakeShakeMonitor? = null
        val controller = controller(recorder, onMonitorCreated = { created = it })
        var actionCalls = 0
        controller.configure(enabledConfig) { actionCalls++ }
        controller.onHostForeground()

        requireNotNull(created).onShake()

        assertEquals(1, actionCalls)
    }
}
