package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Characterization tests for the polymorphic TimelineEvent wire format. The
 * `@JsonClassDiscriminator("kind")` + `@SerialName` annotations define the
 * protocol shape consumed by SnapbugDesktop, so we assert the discriminator and
 * a full round-trip per variant.
 */
class TimelineEventTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun discriminator(event: TimelineEvent): String =
        (json.parseToJsonElement(json.encodeToString(event)) as JsonObject)["kind"]!!.jsonPrimitive.content

    @Test
    fun tapUsesTapDiscriminatorAndRoundTrips() {
        val event: TimelineEvent = TimelineEvent.Tap(tsMs = 100L, screen = "Home", x = 10, y = 20, target = "btn")
        assertEquals("tap", discriminator(event))
        val restored = json.decodeFromString<TimelineEvent>(json.encodeToString(event))
        assertEquals(event, restored)
    }

    @Test
    fun navigationUsesNavigationDiscriminatorAndRoundTrips() {
        val event: TimelineEvent = TimelineEvent.Navigation(tsMs = 1L, screen = null, from = "A", to = "B")
        assertEquals("navigation", discriminator(event))
        assertEquals(event, json.decodeFromString<TimelineEvent>(json.encodeToString(event)))
    }

    @Test
    fun lifecycleUsesLifecycleDiscriminatorAndRoundTrips() {
        val event: TimelineEvent = TimelineEvent.Lifecycle(tsMs = 2L, screen = "S", event = "onResume", activity = "MainActivity")
        assertEquals("lifecycle", discriminator(event))
        assertEquals(event, json.decodeFromString<TimelineEvent>(json.encodeToString(event)))
    }

    @Test
    fun networkUsesNetworkDiscriminatorAndRoundTrips() {
        val event: TimelineEvent = TimelineEvent.Network(
            tsMs = 3L, screen = "S", method = "GET", url = "https://x", status = 200, durationMs = 42L, error = null,
        )
        assertEquals("network", discriminator(event))
        assertEquals(event, json.decodeFromString<TimelineEvent>(json.encodeToString(event)))
    }

    @Test
    fun networkNullableFieldsRoundTrip() {
        val event: TimelineEvent = TimelineEvent.Network(
            tsMs = 4L, screen = null, method = "POST", url = "u", status = null, durationMs = null, error = "timeout",
        )
        val restored = json.decodeFromString<TimelineEvent>(json.encodeToString(event)) as TimelineEvent.Network
        assertEquals(null, restored.status)
        assertEquals(null, restored.durationMs)
        assertEquals("timeout", restored.error)
    }

    @Test
    fun heterogeneousListRoundTripsPreservingVariants() {
        val events: List<TimelineEvent> = listOf(
            TimelineEvent.Tap(1L, "H", 0, 0, null),
            TimelineEvent.Navigation(2L, "H", "H", "D"),
        )
        val restored = json.decodeFromString<List<TimelineEvent>>(json.encodeToString(events))
        assertEquals(2, restored.size)
        assertTrue(restored[0] is TimelineEvent.Tap)
        assertTrue(restored[1] is TimelineEvent.Navigation)
    }
}
