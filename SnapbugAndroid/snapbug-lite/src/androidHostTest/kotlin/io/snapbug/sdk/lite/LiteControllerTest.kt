package io.snapbug.sdk.lite

import androidx.lifecycle.Lifecycle
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [LiteController] touches a lot of Android framework surface (Activity lifecycle, sensors,
 * PixelCopy, Compose) that cannot run in this host-test source set (no Robolectric — see
 * `build.gradle.kts`'s `withHostTest { isReturnDefaultValues = true }`). This covers only its
 * pure parts, as the task brief scopes it: the shake debounce, and the "no ingest key → do
 * nothing" decision that gates [LiteController.start]. [ForegroundTracker] — the pure counter
 * behind the foreground/background connectivity signal — is covered alongside it.
 */
class LiteControllerTest {

    /** [LiteController.configureForTest] resets the debounce window, so leftover state from one
     *  test (or from a real [LiteController.onShake] call, if any ever ran in this process)
     *  cannot leak into the next. */
    @AfterTest
    fun resetDebounceState() {
        LiteController.configureForTest(clock = { 0L }, reportAction = {})
    }

    @Test
    fun `two shakes inside the 2s debounce window trigger exactly one report`() {
        var now = 0L
        var reportCount = 0
        LiteController.configureForTest(clock = { now }, reportAction = { reportCount++ })

        LiteController.onShake()
        now += 500
        LiteController.onShake()

        assertEquals(1, reportCount, "the second shake was inside the debounce window and must not fire again")
    }

    @Test
    fun `a shake exactly at the debounce boundary is not suppressed`() {
        var now = 0L
        var reportCount = 0
        LiteController.configureForTest(clock = { now }, reportAction = { reportCount++ })

        LiteController.onShake()
        now += 2_000
        LiteController.onShake()

        assertEquals(2, reportCount, "2000ms have fully elapsed — this is the next window, not the same one")
    }

    @Test
    fun `a shake after the debounce window triggers another report`() {
        var now = 0L
        var reportCount = 0
        LiteController.configureForTest(clock = { now }, reportAction = { reportCount++ })

        LiteController.onShake()
        now += 5_000
        LiteController.onShake()

        assertEquals(2, reportCount)
    }

    @Test
    fun `missing ingest key means start does nothing`() {
        val config = LiteConfig.fromMap { null }
        assertFalse(LiteController.shouldStart(config))
    }

    @Test
    fun `a secret (non-public) key is also treated as missing`() {
        // LiteConfig.fromMap already refuses a non-"sb_pub_" key (see LiteConfigTest) — confirm
        // that LiteController.shouldStart follows that decision rather than re-deciding on its own.
        val config = LiteConfig.fromMap { key -> if (key == "ai.snapbug.KEY") "sb_sec_abc123" else null }
        assertFalse(LiteController.shouldStart(config))
    }

    @Test
    fun `a valid ingest key means start proceeds`() {
        val config = LiteConfig.fromMap { key -> if (key == "ai.snapbug.KEY") "sb_pub_abc123" else null }
        assertTrue(LiteController.shouldStart(config))
    }

    @Test
    fun `tracker stays foreground across an activity handoff (B starts before A stops)`() {
        val tracker = ForegroundTracker()
        assertTrue(tracker.started()) // A starts
        assertTrue(tracker.started()) // B starts, A not stopped yet (e.g. navigation, rotation)
        assertTrue(tracker.stopped()) // A stops — B is still up, stays foreground
    }

    @Test
    fun `tracker goes background only when the last started activity stops`() {
        val tracker = ForegroundTracker()
        tracker.started()
        assertFalse(tracker.stopped())
    }

    @Test
    fun `a freshly constructed tracker starts in the background`() {
        assertFalse(ForegroundTracker().isForeground)
    }

    @Test
    fun `seeding the tracker once for an already-resumed activity, then its one real stop, returns to background`() {
        // This is the exact balance LiteController.startInternal's seeding relies on: ONE
        // started() call when start() finds hasWindowFocus() already true (the activity was
        // already resumed before the Application-wide callback got a chance to see its real
        // onActivityStarted), matched by exactly ONE real onActivityStopped for that same
        // activity later. If seeding ever fired twice per activity, this would stay foreground.
        val tracker = ForegroundTracker()
        assertTrue(tracker.started()) // the synthetic seed
        assertFalse(tracker.stopped()) // the one real stop that will eventually arrive
    }

    // --- shouldRegisterScreenCapturePrompt (API 34+ screenshot prompt gate) ------------------

    @Test
    fun `screenshot prompt is not registered when the feature is off`() {
        assertFalse(LiteController.shouldRegisterScreenCapturePrompt(screenshotPromptEnabled = false, sdkInt = 35, hasDetectScreenCapturePermission = true))
    }

    @Test
    fun `screenshot prompt is not registered below API 34`() {
        assertFalse(LiteController.shouldRegisterScreenCapturePrompt(screenshotPromptEnabled = true, sdkInt = 33, hasDetectScreenCapturePermission = true))
    }

    @Test
    fun `screenshot prompt is not registered without the host declaring DETECT_SCREEN_CAPTURE`() {
        assertFalse(LiteController.shouldRegisterScreenCapturePrompt(screenshotPromptEnabled = true, sdkInt = 34, hasDetectScreenCapturePermission = false))
    }

    @Test
    fun `screenshot prompt is registered when enabled, API 34+, and the permission is granted`() {
        assertTrue(LiteController.shouldRegisterScreenCapturePrompt(screenshotPromptEnabled = true, sdkInt = 34, hasDetectScreenCapturePermission = true))
    }

    // --- isEffectivelyResumed (seeding gate) -------------------------------------------------

    @Test
    fun `a LifecycleOwner already RESUMED is effectively resumed, even without window focus`() {
        // The dialog-open case this fix exists for: another window has focus, but the
        // activity's own lifecycle state is the ground truth.
        assertTrue(LiteController.isEffectivelyResumed(Lifecycle.State.RESUMED, hasWindowFocus = false))
    }

    @Test
    fun `a LifecycleOwner only STARTED (not yet RESUMED) is not effectively resumed`() {
        assertFalse(LiteController.isEffectivelyResumed(Lifecycle.State.STARTED, hasWindowFocus = true))
    }

    @Test
    fun `a non-LifecycleOwner activity falls back to hasWindowFocus`() {
        assertTrue(LiteController.isEffectivelyResumed(currentState = null, hasWindowFocus = true))
        assertFalse(LiteController.isEffectivelyResumed(currentState = null, hasWindowFocus = false))
    }
}
