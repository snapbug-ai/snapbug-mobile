package io.snapbug.sdk.network.core.mapper

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Characterization tests for the websocket mock helpers: id list serialization
 * and the error-tolerant mock-message parser.
 */
class WebsocketMapperTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun webSocketIdsToJsonArraySerializesStrings() {
        val out = webSocketIdsToJsonArray(listOf("a", "b", "c"))
        val arr = json.parseToJsonElement(out).jsonArray
        assertEquals(listOf("a", "b", "c"), arr.map { it.jsonPrimitive.content })
    }

    @Test
    fun webSocketIdsToJsonArrayEmpty() {
        assertEquals("[]", webSocketIdsToJsonArray(emptyList()))
    }

    @Test
    fun parseWebSocketMockMessageValid() {
        val parsed = parseWebSocketMockMessage("""{ "id": "msg-1", "message": "hi" }""")
        assertEquals("msg-1", parsed!!.id)
        assertEquals("hi", parsed.message)
    }

    @Test
    fun parseWebSocketMockMessageInvalidReturnsNull() {
        assertNull(parseWebSocketMockMessage("not json"))
        assertNull(parseWebSocketMockMessage("""{ "id": "only-id" }"""))
    }
}
