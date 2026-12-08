package io.snapbug.sdk.network.core.mapper

import io.snapbug.sdk.network.core.model.MockNetworkResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Characterization tests for parsing/writing mock network responses (protocol with
 * SnapbugDesktop). Covers Body + ErrorThrow variants, default coalescing and the
 * error-tolerant parse contract.
 */
class MockResponseToJsonTest {

    @Test
    fun parseBodyResponseMapsAllFields() {
        val jsonString = """
            [
              {
                "expectation": { "urlPattern": ".*/users", "method": "GET" },
                "response": {
                  "httpCode": 200,
                  "body": "{\"ok\":true}",
                  "mediaType": "application/json",
                  "delay": 150,
                  "headers": { "X-Test": "1" },
                  "errorException": null
                }
              }
            ]
        """.trimIndent()

        val mocks = parseMockResponses(jsonString)
        assertEquals(1, mocks.size)
        val mock = mocks.single()
        assertEquals(".*/users", mock.expectation.urlPattern)
        assertEquals("GET", mock.expectation.method)
        val body = mock.response as MockNetworkResponse.Response.Body
        assertEquals(200, body.httpCode)
        assertEquals("{\"ok\":true}", body.body)
        assertEquals("application/json", body.mediaType)
        assertEquals(150L, body.delay)
        assertEquals(mapOf("X-Test" to "1"), body.headers)
    }

    @Test
    fun parseErrorThrowResponseTakesPrecedenceOverHttpCode() {
        // errorException is checked first in mapResponseToDomain.
        val jsonString = """
            [
              {
                "expectation": { "urlPattern": ".*", "method": "*" },
                "response": {
                  "httpCode": 500,
                  "body": null,
                  "mediaType": null,
                  "delay": null,
                  "headers": null,
                  "errorException": "java.io.IOException"
                }
              }
            ]
        """.trimIndent()

        val mock = parseMockResponses(jsonString).single()
        val err = mock.response as MockNetworkResponse.Response.ErrorThrow
        assertEquals("java.io.IOException", err.classPath)
        // delay defaults to 0L when null
        assertEquals(0L, err.delay)
    }

    @Test
    fun parseBodyDefaultsCoalesceWhenNull() {
        val jsonString = """
            [
              {
                "expectation": { "urlPattern": "x", "method": "POST" },
                "response": {
                  "httpCode": 204,
                  "body": null,
                  "mediaType": null,
                  "delay": null,
                  "headers": null,
                  "errorException": null
                }
              }
            ]
        """.trimIndent()

        val body = parseMockResponses(jsonString).single().response as MockNetworkResponse.Response.Body
        assertEquals(204, body.httpCode)
        assertEquals("", body.body)
        assertEquals("", body.mediaType)
        assertEquals(0L, body.delay)
        assertEquals(emptyMap(), body.headers)
    }

    @Test
    fun parseSkipsEntryWithNeitherHttpCodeNorException() {
        // mapResponseToDomain returns null -> mapNotNull drops it.
        val jsonString = """
            [
              {
                "expectation": { "urlPattern": "a", "method": "GET" },
                "response": {
                  "httpCode": null,
                  "body": "ignored",
                  "mediaType": null,
                  "delay": null,
                  "headers": null,
                  "errorException": null
                }
              }
            ]
        """.trimIndent()
        assertTrue(parseMockResponses(jsonString).isEmpty())
    }

    @Test
    fun parseInvalidJsonReturnsEmptyList() {
        assertTrue(parseMockResponses("not json").isEmpty())
        assertTrue(parseMockResponses("{}").isEmpty())
    }

    @Test
    fun writeThenParseBodyRoundTrips() {
        val mocks = listOf(
            MockNetworkResponse(
                expectation = MockNetworkResponse.Expectation(urlPattern = ".*/v1", method = "PUT"),
                response = MockNetworkResponse.Response.Body(
                    httpCode = 201,
                    body = "created",
                    delay = 10L,
                    mediaType = "text/plain",
                    headers = mapOf("A" to "B"),
                ),
            ),
        )
        val restored = parseMockResponses(writeMockResponsesToJson(mocks)).single()
        assertEquals(".*/v1", restored.expectation.urlPattern)
        assertEquals("PUT", restored.expectation.method)
        val body = restored.response as MockNetworkResponse.Response.Body
        assertEquals(201, body.httpCode)
        assertEquals("created", body.body)
        assertEquals(10L, body.delay)
        assertEquals("text/plain", body.mediaType)
        assertEquals(mapOf("A" to "B"), body.headers)
    }

    @Test
    fun writeThenParseErrorThrowRoundTrips() {
        val mocks = listOf(
            MockNetworkResponse(
                expectation = MockNetworkResponse.Expectation(urlPattern = ".*", method = "*"),
                response = MockNetworkResponse.Response.ErrorThrow(
                    classPath = "java.net.SocketTimeoutException",
                    delay = 5L,
                ),
            ),
        )
        val restored = parseMockResponses(writeMockResponsesToJson(mocks)).single()
        val err = restored.response as MockNetworkResponse.Response.ErrorThrow
        assertEquals("java.net.SocketTimeoutException", err.classPath)
        assertEquals(5L, err.delay)
    }

    @Test
    fun writeEmptyListProducesEmptyJsonArray() {
        assertEquals("[]", writeMockResponsesToJson(emptyList()))
    }
}
