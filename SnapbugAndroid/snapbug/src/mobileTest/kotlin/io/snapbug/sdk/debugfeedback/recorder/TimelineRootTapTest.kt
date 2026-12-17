package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.ui.geometry.Rect
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Tests [recordComposeTap], [SnapbugTimelineRoot]'s pointer handler body, without
 * `compose-ui-test`. `root` stands in for `coordinates.findRootCoordinates()`: an identity
 * token distinguishing the main window from a `Dialog`/`Popup`; two `Any()` tokens are never
 * `===`, like two different composition roots.
 */
class TimelineRootTapTest {

    private val fakeRoot = Any()

    @BeforeTest
    fun setUp() {
        TapTargetRegistry.clear()
        TimelineStore.configure(maxEvents = 50, maxAgeSeconds = 180, screenNameProvider = { "Booking" })
    }

    @AfterTest
    fun tearDown() {
        TimelineStore.shutdown()
        TapTargetRegistry.clear()
    }

    @Test
    fun `a tap on a registered target is recorded with its identifier`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "booking_save", role = "Button", bounds = Rect(0f, 0f, 100f, 50f), root = fakeRoot)

        recordComposeTap(windowX = 10f, windowY = 10f, root = fakeRoot)

        val tap = TimelineStore.snapshot()!!.events.single() as TimelineEvent.Tap
        assertEquals("booking_save", tap.target)
        assertEquals(10, tap.x)
        assertEquals(10, tap.y)
        assertEquals("Booking", tap.screen)
    }

    @Test
    fun `a tap on empty space is still recorded without a label`() {
        recordComposeTap(windowX = 7f, windowY = 9f, root = fakeRoot)

        val tap = TimelineStore.snapshot()!!.events.single() as TimelineEvent.Tap
        assertNull(tap.target)
        assertEquals(7, tap.x)
        assertEquals(9, tap.y)
    }

    @Test
    fun `a tap with no root token yet is still recorded with coordinates and a null label`() {
        // First frame: onGloballyPositioned has not delivered coordinates, so root = null.
        // A coordinate match alone must not produce a label.
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "booking_save", role = "Button", bounds = Rect(0f, 0f, 100f, 50f), root = fakeRoot)

        recordComposeTap(windowX = 10f, windowY = 10f, root = null)

        val tap = TimelineStore.snapshot()!!.events.single() as TimelineEvent.Tap
        assertNull(tap.target)
        assertEquals(10, tap.x)
        assertEquals(10, tap.y)
    }

    @Test
    fun `a tap whose root token does not match any target is recorded without a label`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "booking_save", role = "Button", bounds = Rect(0f, 0f, 100f, 50f), root = fakeRoot)

        recordComposeTap(windowX = 10f, windowY = 10f, root = Any())

        val tap = TimelineStore.snapshot()!!.events.single() as TimelineEvent.Tap
        assertNull(tap.target)
    }

    @Test
    fun `taps are dropped while the timeline is off`() {
        TimelineStore.shutdown()

        recordComposeTap(windowX = 1f, windowY = 1f, root = fakeRoot)

        assertNull(TimelineStore.snapshot())
    }
}
