package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineStoreTest {

    @AfterTest
    fun tearDown() = TimelineStore.shutdown()

    @Test
    fun `snapshot is null until configured`() {
        TimelineStore.shutdown()
        assertNull(TimelineStore.snapshot())
    }

    @Test
    fun `recorded events land in the snapshot with screen and timestamp filled in`() {
        TimelineStore.configure(maxEvents = 10, maxAgeSeconds = 180, screenNameProvider = { "Home" })

        TimelineStore.record { ts, screen ->
            TimelineEvent.Tap(tsMs = ts, screen = screen, x = 1, y = 2, target = "save_button")
        }

        val snapshot = TimelineStore.snapshot()!!
        assertEquals(1, snapshot.events.size)
        val tap = snapshot.events.first() as TimelineEvent.Tap
        assertEquals("Home", tap.screen)
        assertTrue(tap.tsMs > 0)
        assertEquals("Home", snapshot.screenAtCapture)
        assertEquals(180_000L, snapshot.windowMs)
    }

    @Test
    fun `a throwing screen name provider does not break recording`() {
        TimelineStore.configure(maxEvents = 10, maxAgeSeconds = 180, screenNameProvider = { error("boom") })

        TimelineStore.record { ts, screen ->
            TimelineEvent.Tap(tsMs = ts, screen = screen, x = 0, y = 0, target = null)
        }

        val snapshot = TimelineStore.snapshot()!!
        assertEquals(1, snapshot.events.size)
        assertNull(snapshot.events.first().screen)
    }

    @Test
    fun `navigation events are emitted only when the screen name changes`() {
        var screen = "A"
        TimelineStore.configure(maxEvents = 10, maxAgeSeconds = 180, screenNameProvider = { screen })

        TimelineStore.pollNavigationOnce()
        TimelineStore.pollNavigationOnce()
        screen = "B"
        TimelineStore.pollNavigationOnce()

        val navigations = TimelineStore.snapshot()!!.events.filterIsInstance<TimelineEvent.Navigation>()
        assertEquals(1, navigations.size)
        assertEquals("A", navigations.first().from)
        assertEquals("B", navigations.first().to)
    }

    @Test
    fun `shutdown drops the buffer`() {
        TimelineStore.configure(maxEvents = 10, maxAgeSeconds = 180, screenNameProvider = null)
        TimelineStore.record { ts, screen ->
            TimelineEvent.Tap(tsMs = ts, screen = screen, x = 0, y = 0, target = null)
        }
        TimelineStore.shutdown()
        assertNull(TimelineStore.snapshot())
    }
}
