package io.snapbug.sdk.plugins.analytics

import io.snapbug.sdk.plugins.analytics.builder.AnalyticsBuilder
import io.snapbug.sdk.plugins.analytics.mapper.analyticsItemsListToJson
import io.snapbug.sdk.plugins.analytics.mapper.analyticsItemsToJson
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import io.snapbug.sdk.plugins.analytics.model.analyticsProperty
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalyticsMapperTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun analyticsItemsToJsonWrapsSingleItemInArray() {
        val item = AnalyticsItem(
            id = "id-1",
            analyticsTableId = "table-1",
            eventName = "purchase",
            createdAt = 1700000000000L,
            properties = listOf("price" analyticsProperty "9.99", "currency" analyticsProperty "USD"),
        )

        val arr = json.parseToJsonElement(analyticsItemsToJson(item)).jsonArray
        assertEquals(1, arr.size)
        val obj = arr.single() as JsonObject
        assertEquals("id-1", obj["id"]!!.jsonPrimitive.content)
        assertEquals("table-1", obj["analyticsTableId"]!!.jsonPrimitive.content)
        assertEquals("purchase", obj["eventName"]!!.jsonPrimitive.content)
        assertEquals("1700000000000", obj["createdAt"]!!.jsonPrimitive.content)

        val props = obj["properties"]!!.jsonArray
        assertEquals(2, props.size)
        val first = props.first() as JsonObject
        assertEquals("price", first["name"]!!.jsonPrimitive.content)
        assertEquals("9.99", first["value"]!!.jsonPrimitive.content)
    }

    @Test
    fun analyticsItemsListToJsonEmptyReturnsEmptyArray() {
        assertEquals("[]", analyticsItemsListToJson(emptyList()))
    }

    @Test
    fun analyticsItemsListToJsonContainsAllEventNames() {
        val items = listOf(
            AnalyticsItem(id = "1", analyticsTableId = "t", eventName = "e1", createdAt = 1L, properties = emptyList()),
            AnalyticsItem(id = "2", analyticsTableId = "t", eventName = "e2", createdAt = 2L, properties = listOf("k" analyticsProperty "v")),
        )

        val arr = json.parseToJsonElement(analyticsItemsListToJson(items)).jsonArray
        assertEquals(2, arr.size)
        assertEquals("e1", (arr[0] as JsonObject)["eventName"]!!.jsonPrimitive.content)
        assertEquals("e2", (arr[1] as JsonObject)["eventName"]!!.jsonPrimitive.content)
    }

    @Test
    fun analyticsPropertyInfixBuildsConfig() {
        val config = "key" analyticsProperty "value"
        assertEquals("key", config.name)
        assertEquals("value", config.value)
    }

    @Test
    fun analyticsEventVarargConstructorCollectsProperties() {
        val event = AnalyticsEvent(
            "signup",
            "method" analyticsProperty "email",
            "plan" analyticsProperty "pro",
        )
        assertEquals("signup", event.eventName)
        assertEquals(2, event.properties.size)
        assertEquals("method", event.properties[0].name)
    }

    @Test
    fun builderLogEventsRegistersItemsWithEventDataAndGeneratedFields() {
        val plugin = RecordingAnalyticsPlugin()
        val builder = AnalyticsBuilder(analyticsTableId = "tbl", analyticsPlugin = plugin)

        builder.logEvents(
            AnalyticsEvent("a", "x" analyticsProperty "1"),
            AnalyticsEvent("b"),
        )

        assertEquals(1, plugin.registered.size)
        val items = plugin.registered.single()
        assertEquals(2, items.size)
        assertEquals("tbl", items[0].analyticsTableId)
        assertEquals("a", items[0].eventName)
        assertEquals(listOf("x"), items[0].properties.map { it.name })
        assertEquals("b", items[1].eventName)
        assertTrue(items[1].properties.isEmpty())
        // generated fields are present and non-blank
        assertTrue(items[0].id.isNotEmpty())
        assertTrue(items[0].createdAt > 0L)
        // each item gets a unique id
        assertTrue(items[0].id != items[1].id)
    }

    @Test
    fun builderWithNullPluginDoesNotThrow() {
        val builder = AnalyticsBuilder(analyticsTableId = "tbl", analyticsPlugin = null)
        builder.logEvents(AnalyticsEvent("noop"))
    }

    private class RecordingAnalyticsPlugin : SnapbugAnalyticsPlugin {
        val registered = mutableListOf<List<AnalyticsItem>>()
        override val key: String = "Analytics"
        override suspend fun onMessageReceived(method: String, body: String) = Unit
        override suspend fun onConnectedToServer() = Unit
        override fun registerAnalytics(analyticsItems: List<AnalyticsItem>) {
            registered += analyticsItems
        }
        override fun snapshot(): String = "[]"
    }
}
