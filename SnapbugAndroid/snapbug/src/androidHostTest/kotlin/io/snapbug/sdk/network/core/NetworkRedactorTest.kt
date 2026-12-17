package io.snapbug.sdk.network.core

import io.snapbug.sdk.network.core.NetworkRedactor.Companion.MASK
import io.snapbug.sdk.network.core.plugin.SnapbugNetworkPluginImpl
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkRedactorTest {

    private val redactor = NetworkRedactor()

    private fun field(json: String, vararg path: String): String {
        var element = Json.parseToJsonElement(json)
        path.forEach { element = element.jsonObject.getValue(it) }
        return element.jsonPrimitive.content
    }

    @Test
    fun `masks secret headers in requests and responses, whatever their case`() {
        val request = """{"url":"https://a.io/","requestHeaders":{"authorization":"Bearer abc","Accept":"json"}}"""
        val response = """{"responseHeaders":{"Set-Cookie":"sid=1"},"requestHeaders":{"X-API-KEY":"k"}}"""

        val maskedRequest = redactor.redactMessage(request)
        val maskedResponse = redactor.redactMessage(response)

        assertEquals(MASK, field(maskedRequest, "requestHeaders", "authorization"))
        assertEquals("json", field(maskedRequest, "requestHeaders", "Accept"))
        assertEquals(MASK, field(maskedResponse, "responseHeaders", "Set-Cookie"))
        assertEquals(MASK, field(maskedResponse, "requestHeaders", "X-API-KEY"))
    }

    @Test
    fun `masks secret fields in nested JSON bodies in any naming style`() {
        val body = """{"user":{"access_token":"t1","refreshToken":"t2","name":"Ann"},"items":[{"password":"p"}]}"""
        val message = """{"responseBody":${Json.encodeToString(String.serializer(), body)}}"""

        val masked = field(redactor.redactMessage(message), "responseBody")

        assertFalse("t1" in masked || "t2" in masked || "\"p\"" in masked, masked)
        assertTrue("Ann" in masked)
    }

    @Test
    fun `keeps a token field that holds an object, like a crypto token`() {
        val body = """{"token":{"symbol":"USDT"},"tokens":["BTC"]}"""

        assertEquals(body, redactor.redactBody(body))
    }

    @Test
    fun `masks secret query parameters and form fields`() {
        assertEquals("https://a.io/cb?code=1&access_token=$MASK#top", redactor.redactUrl("https://a.io/cb?code=1&access_token=x#top"))
        assertEquals("grant_type=password&password=$MASK&client_secret=$MASK", redactor.redactBody("grant_type=password&password=p&client_secret=s"))
    }

    @Test
    fun `leaves plain text bodies and messages without secrets untouched`() {
        val message = """{"url":"https://a.io/x","responseBody":"hello world","requestHeaders":{"Accept":"*/*"}}"""

        assertEquals(message, redactor.redactMessage(message))
    }

    @Test
    fun `custom names extend the rules and empty sets turn them off`() {
        val custom = NetworkRedactor(headers = setOf("X-Client-Secret"), fields = setOf("pinCode"))
        val message = """{"requestHeaders":{"x-client-secret":"s","Authorization":"a"},"requestBody":"{\"pin_code\":\"1234\"}"}"""

        val masked = custom.redactMessage(message)

        assertEquals(MASK, field(masked, "requestHeaders", "x-client-secret"))
        assertEquals("a", field(masked, "requestHeaders", "Authorization"))
        assertFalse("1234" in field(masked, "requestBody"))
        assertEquals(message, NetworkRedactor(emptySet(), emptySet()).redactMessage(message))
    }

    @Test
    fun `masks the message of a WebSocket event`() {
        val event = """{"event":"sent","url":"wss://a.io/ws?token=x","message":"{\"apiKey\":\"k\"}"}"""

        val masked = redactor.redactMessage(event)

        assertEquals("wss://a.io/ws?token=$MASK", field(masked, "url"))
        assertFalse("\"k\"" in field(masked, "message"))
    }

    @Test
    fun `bridge messages from iOS, Flutter and React Native get the default rules`() {
        val fromSwift = """{"snapbugCallId":"ios_1","requestHeaders":{"Authorization":"Bearer abc"}}"""

        val masked = SnapbugNetworkPluginImpl.redactBridgeMessage(fromSwift)

        assertEquals(MASK, field(masked, "requestHeaders", "Authorization"))
    }
}
