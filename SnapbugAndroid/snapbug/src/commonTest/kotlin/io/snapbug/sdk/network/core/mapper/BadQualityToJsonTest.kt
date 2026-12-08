package io.snapbug.sdk.network.core.mapper

import io.snapbug.sdk.network.core.model.BadQualityConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Characterization tests for the BadQualityConfig <-> JSON mappers.
 * The mappers are the only public/serialized contract with SnapbugDesktop, so we
 * assert the serialized shape and a full round-trip preserves domain values.
 */
class BadQualityToJsonTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun parse(s: String): JsonObject = json.parseToJsonElement(s) as JsonObject

    private fun config(
        errorProbability: Double = 0.5,
        errors: List<BadQualityConfig.Error> = emptyList(),
    ) = BadQualityConfig(
        latency = BadQualityConfig.LatencyConfig(
            latencyTriggerProbability = 0.25f,
            minLatencyMs = 100L,
            maxLatencyMs = 900L,
        ),
        errorProbability = errorProbability,
        errors = errors,
    )

    @Test
    fun toJsonStringEmitsLatencyAndProbability() {
        val obj = parse(config().toJsonString())

        val latency = obj["latency"]!! as JsonObject
        assertEquals("0.25", latency["latencyTriggerProbability"]!!.jsonPrimitive.content)
        assertEquals("100", latency["minLatencyMs"]!!.jsonPrimitive.content)
        assertEquals("900", latency["maxLatencyMs"]!!.jsonPrimitive.content)
        assertEquals("0.5", obj["errorProbability"]!!.jsonPrimitive.content)
        assertTrue(obj["errors"]!!.jsonArray.isEmpty())
    }

    @Test
    fun bodyErrorSerializesCodeBodyContentTypeAndOmitsException() {
        val cfg = config(
            errors = listOf(
                BadQualityConfig.Error(
                    weight = 2f,
                    type = BadQualityConfig.Error.Type.Body(
                        errorCode = 503,
                        errorBody = "{\"err\":true}",
                        errorContentType = "application/json",
                    ),
                ),
            ),
        )
        val obj = parse(cfg.toJsonString())
        val error = obj["errors"]!!.jsonArray.single() as JsonObject

        assertEquals("2.0", error["weight"]!!.jsonPrimitive.content)
        assertEquals("503", error["errorCode"]!!.jsonPrimitive.content)
        assertEquals("{\"err\":true}", error["errorBody"]!!.jsonPrimitive.content)
        assertEquals("application/json", error["errorContentType"]!!.jsonPrimitive.content)
        // ErrorThrow-specific field has a null default and encodeDefaults=false -> omitted
        assertTrue(!error.containsKey("errorException"))
    }

    @Test
    fun errorThrowSerializesClassPathOnly() {
        val cfg = config(
            errors = listOf(
                BadQualityConfig.Error(
                    weight = 1f,
                    type = BadQualityConfig.Error.Type.ErrorThrow("java.io.IOException"),
                ),
            ),
        )
        val obj = parse(cfg.toJsonString())
        val error = obj["errors"]!!.jsonArray.single() as JsonObject
        assertEquals("java.io.IOException", error["errorException"]!!.jsonPrimitive.content)
        assertTrue(!error.containsKey("errorCode"))
        assertTrue(!error.containsKey("errorBody"))
    }

    @Test
    fun roundTripPreservesBodyError() {
        val original = config(
            errorProbability = 0.33,
            errors = listOf(
                BadQualityConfig.Error(
                    weight = 3f,
                    type = BadQualityConfig.Error.Type.Body(
                        errorCode = 500,
                        errorBody = "boom",
                        errorContentType = "text/plain",
                    ),
                ),
            ),
        )
        val restored = parseBadQualityConfig(original.toJsonString())!!

        assertEquals(original.errorProbability, restored.errorProbability)
        assertEquals(0.25f, restored.latency.latencyTriggerProbability)
        assertEquals(100L, restored.latency.minLatencyMs)
        assertEquals(900L, restored.latency.maxLatencyMs)
        val restoredError = restored.errors.single()
        assertEquals(3f, restoredError.weight)
        val body = restoredError.type as BadQualityConfig.Error.Type.Body
        assertEquals(500, body.errorCode)
        assertEquals("boom", body.errorBody)
        assertEquals("text/plain", body.errorContentType)
    }

    @Test
    fun roundTripPreservesErrorThrow() {
        val original = config(
            errors = listOf(
                BadQualityConfig.Error(
                    weight = 1f,
                    type = BadQualityConfig.Error.Type.ErrorThrow("java.lang.RuntimeException"),
                ),
            ),
        )
        val restored = parseBadQualityConfig(original.toJsonString())!!
        val type = restored.errors.single().type as BadQualityConfig.Error.Type.ErrorThrow
        assertEquals("java.lang.RuntimeException", type.classPath)
    }

    @Test
    fun parseInvalidJsonReturnsNull() {
        assertNull(parseBadQualityConfig("not json"))
        assertNull(parseBadQualityConfig("{}"))
    }
}
