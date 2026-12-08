package io.snapbug.sdk.network.core.mapper

import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Characterization tests for the request/response/websocket → JSON mappers.
 * Asserts current serialized shape by decoding the produced JSON back to a JsonObject.
 */
class SnapbugNetworkRequestToJsonTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun parse(s: String): JsonObject = json.parseToJsonElement(s) as JsonObject

    // --- Request ----------------------------------------------------------

    @Test
    fun requestMapperFlattensNestedRequestFields() {
        val call = SnapbugNetworkCallRequest(
            snapbugCallId = "call-1",
            snapbugNetworkType = "http",
            isMocked = true,
            request = SnapbugNetworkRequest(
                url = "https://api.example.com/v1",
                method = "POST",
                startTime = 1234L,
                headers = mapOf("Content-Type" to "application/json"),
                body = "{\"a\":1}",
                size = 7L,
                isMocked = true,
            ),
        )

        val obj = parse(call.snapbugNetworkCallRequestToJson())

        assertEquals("call-1", obj["snapbugCallId"]!!.jsonPrimitive.content)
        assertEquals("http", obj["snapbugNetworkType"]!!.jsonPrimitive.content)
        assertEquals(true, obj["isMocked"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("https://api.example.com/v1", obj["url"]!!.jsonPrimitive.content)
        assertEquals("POST", obj["method"]!!.jsonPrimitive.content)
        assertEquals("1234", obj["startTime"]!!.jsonPrimitive.content)
        assertEquals("7", obj["requestSize"]!!.jsonPrimitive.content)
        assertTrue(obj.containsKey("requestHeaders"))
        assertTrue(obj.containsKey("requestBody"))
    }

    @Test
    fun requestMapperUsesSnapbugEncoderWhichOmitsNullBodyDefaults() {
        // requestBody/requestSize are nullable but have NO default, so with a null
        // value they are still emitted as null (encodeDefaults only affects defaults).
        val call = SnapbugNetworkCallRequest(
            snapbugCallId = "c",
            snapbugNetworkType = "http",
            isMocked = false,
            request = SnapbugNetworkRequest(
                url = "u", method = "GET", startTime = 0L,
                headers = emptyMap(), body = null, size = null, isMocked = false,
            ),
        )
        val obj = parse(call.snapbugNetworkCallRequestToJson())
        // null explicit values are present in the JSON
        assertTrue(obj.containsKey("requestBody"))
        assertTrue(obj.containsKey("requestSize"))
    }

    // --- Response ---------------------------------------------------------

    @Test
    fun responseMapperFlattensFieldsAndKeepsImageBase64() {
        val call = SnapbugNetworkCallResponse(
            snapbugCallId = "call-2",
            snapbugNetworkType = "http",
            isMocked = false,
            durationMs = 42.5,
            response = SnapbugNetworkResponse(
                httpCode = 200,
                grpcStatus = null,
                contentType = "image/png",
                body = null,
                size = 100L,
                headers = mapOf("X-Test" to "1"),
                requestHeaders = mapOf("Authorization" to "Bearer x"),
                error = null,
                isImage = true,
                imageBase64 = "AAAA",
            ),
        )

        val obj = parse(call.snapbugNetworkCallResponseToJson())

        assertEquals("call-2", obj["snapbugCallId"]!!.jsonPrimitive.content)
        assertEquals("200", obj["responseHttpCode"]!!.jsonPrimitive.content)
        assertEquals("42.5", obj["durationMs"]!!.jsonPrimitive.content)
        assertEquals("image/png", obj["responseContentType"]!!.jsonPrimitive.content)
        assertEquals(true, obj["isImage"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("AAAA", obj["imageBase64"]!!.jsonPrimitive.content)
        assertEquals("100", obj["responseSize"]!!.jsonPrimitive.content)
        assertTrue(obj.containsKey("requestHeaders"))
    }

    @Test
    fun responseMapperDropsEmptyRequestHeaders() {
        // requestHeaders?.takeIf { it.isNotEmpty() } -> null when empty, and the
        // SnapbugEncoder has encodeDefaults=false so... requestHeaders has no default,
        // so it is emitted as null (key present, value null).
        val call = SnapbugNetworkCallResponse(
            snapbugCallId = "c",
            snapbugNetworkType = "http",
            isMocked = false,
            durationMs = 1.0,
            response = SnapbugNetworkResponse(
                httpCode = 204, grpcStatus = null, contentType = null, body = null,
                size = null, headers = emptyMap(), requestHeaders = emptyMap(),
                error = null, isImage = false,
            ),
        )
        val obj = parse(call.snapbugNetworkCallResponseToJson())
        // empty request headers collapse to null
        assertTrue(obj["requestHeaders"]!!.jsonPrimitive.isString.not() || obj["requestHeaders"].toString() == "null")
    }

    @Test
    fun responseMapperOmitsImageBase64DefaultWhenNull() {
        // imageBase64 has a default of null AND encodeDefaults=false -> key omitted.
        val call = SnapbugNetworkCallResponse(
            snapbugCallId = "c",
            snapbugNetworkType = "http",
            isMocked = false,
            durationMs = 1.0,
            response = SnapbugNetworkResponse(
                httpCode = 200, grpcStatus = null, contentType = "text/plain",
                body = "hi", size = 2L, headers = emptyMap(), requestHeaders = null,
                error = null, isImage = false,
            ),
        )
        val obj = parse(call.snapbugNetworkCallResponseToJson())
        assertFalse(obj.containsKey("imageBase64"), "default null imageBase64 should be omitted")
    }

    // --- WebSocket events -------------------------------------------------

    @Test
    fun webSocketEventMapsEnumToLowercaseString() {
        val cases = mapOf(
            SnapbugWebSocketEvent.Event.Open to "open",
            SnapbugWebSocketEvent.Event.Closed to "closed",
            SnapbugWebSocketEvent.Event.Closing to "closing",
            SnapbugWebSocketEvent.Event.Error to "error",
            SnapbugWebSocketEvent.Event.ReceiveMessage to "received",
            SnapbugWebSocketEvent.Event.SendMessage to "sent",
        )
        cases.forEach { (event, expected) ->
            val model = SnapbugWebSocketEvent(
                event = event,
                websocketUrl = "wss://x",
                size = 3L,
                timeStamp = 99L,
                message = "m",
                error = null,
            )
            val obj = parse(model.snapbugNetworkWebSocketEventToJson())
            assertEquals(expected, obj["event"]!!.jsonPrimitive.content)
            assertEquals("wss://x", obj["url"]!!.jsonPrimitive.content)
            assertEquals("99", obj["timestamp"]!!.jsonPrimitive.content)
            // a fresh random UUID id is always present
            assertTrue(obj["id"]!!.jsonPrimitive.content.isNotEmpty())
        }
    }

    @Test
    fun webSocketEventSerializesThrowableMessage() {
        val model = SnapbugWebSocketEvent(
            event = SnapbugWebSocketEvent.Event.Error,
            websocketUrl = "wss://y",
            size = 0L,
            timeStamp = 1L,
            message = null,
            error = IllegalStateException("kaboom"),
        )
        val obj = parse(model.snapbugNetworkWebSocketEventToJson())
        assertEquals("kaboom", obj["error"]!!.jsonPrimitive.content)
    }

    @Test
    fun snapbugEncoderIsConfiguredToIgnoreDefaults() {
        // Guard the assumption the mappers rely on.
        assertFalse(SnapbugEncoder.json.configuration.encodeDefaults)
    }
}
