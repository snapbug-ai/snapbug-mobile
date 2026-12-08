package io.snapbug.sdk.apollo

import com.apollographql.apollo.api.http.ByteStringHttpBody
import com.apollographql.apollo.api.http.HttpBody
import com.apollographql.apollo.api.http.HttpMethod
import com.apollographql.apollo.api.http.HttpRequest
import com.apollographql.apollo.api.http.HttpResponse
import com.apollographql.apollo.network.http.HttpInterceptorChain
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.encodeUtf8
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GRAPHQL_QUERY = """{"operationName":"Launches","variables":{}}"""
private const val GRAPHQL_RESULT = """{"data":{"launches":[]}}"""

class SnapbugApolloInterceptorTest {

    @Test
    fun `logs request and response of a GraphQL call`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = interceptor(plugin)

        interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(GRAPHQL_RESULT)).readBody()

        val request = assertNotNull(plugin.requests.singleOrNull())
        assertEquals("https://example.com/graphql", request.request.url)
        assertEquals("POST", request.request.method)
        assertEquals(GRAPHQL_QUERY, request.request.body)
        assertEquals("Bearer token", request.request.headers["Authorization"])

        val response = assertNotNull(plugin.responses.singleOrNull())
        assertEquals(request.snapbugCallId, response.snapbugCallId)
        assertEquals(200, response.response.httpCode)
        assertEquals(GRAPHQL_RESULT, response.response.body)
        assertEquals(GRAPHQL_RESULT.length.toLong(), response.response.size)
        assertEquals("Bearer token", response.response.requestHeaders?.get("Authorization"))
    }

    @Test
    fun `passes the response body through unconsumed`() = runTest {
        val interceptor = interceptor(RecordingNetworkPlugin())

        val body = interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(GRAPHQL_RESULT)).readBody()

        assertEquals(GRAPHQL_RESULT, body)
    }

    @Test
    fun `reports the response only once the body ends`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = interceptor(plugin)

        val response = interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(GRAPHQL_RESULT))

        assertTrue(plugin.responses.isEmpty(), "response logged before its body was read")
        response.readBody()
        assertEquals(1, plugin.responses.size)
    }

    @Test
    fun `truncates a large response body but reports its full size`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = interceptor(plugin)
        val huge = "x".repeat((SNAPBUG_APOLLO_MAX_BODY_BYTES + 1_000L).toInt())

        interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(huge)).readBody()

        val response = assertNotNull(plugin.responses.singleOrNull())
        assertEquals(huge.length.toLong(), response.response.size)
        assertEquals(SNAPBUG_APOLLO_MAX_BODY_BYTES, response.response.body?.length?.toLong())
    }

    @Test
    fun `does not buffer an oversized request body`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = interceptor(plugin)
        val upload = CountingHttpBody("y".repeat((SNAPBUG_APOLLO_MAX_BODY_BYTES + 1_000L).toInt()))

        interceptor.intercept(postRequest(body = upload), chain(GRAPHQL_RESULT)).readBody()

        val request = assertNotNull(plugin.requests.singleOrNull())
        assertNull(request.request.body, "an upload-sized body must not be pulled into memory")
        assertEquals(upload.contentLength, request.request.size)
        assertEquals(0, upload.writeCount, "the oversized body must not be read by the interceptor")
    }

    @Test
    fun `logs a failure and rethrows it`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = interceptor(plugin)
        val failing = object : HttpInterceptorChain {
            override suspend fun proceed(request: HttpRequest): HttpResponse =
                throw IllegalStateException("boom")
        }

        assertFailsWith<IllegalStateException> {
            interceptor.intercept(postRequest(GRAPHQL_QUERY), failing)
        }

        val response = assertNotNull(plugin.responses.singleOrNull())
        assertEquals("boom", response.response.error)
        assertNull(response.response.httpCode)
    }

    @Test
    fun `passes through when the SDK is not running`() = runTest {
        val interceptor = SnapbugApolloInterceptor(
            shouldLog = { true },
            isImage = null,
            pluginProvider = { null },
        )

        val body = interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(GRAPHQL_RESULT)).readBody()

        assertEquals(GRAPHQL_RESULT, body)
    }

    @Test
    fun `honours shouldLog`() = runTest {
        val plugin = RecordingNetworkPlugin()
        val interceptor = SnapbugApolloInterceptor(
            shouldLog = { false },
            isImage = null,
            pluginProvider = { plugin },
        )

        interceptor.intercept(postRequest(GRAPHQL_QUERY), chain(GRAPHQL_RESULT)).readBody()

        assertTrue(plugin.requests.isEmpty())
        assertTrue(plugin.responses.isEmpty())
    }

    private fun interceptor(plugin: SnapbugNetworkPlugin) = SnapbugApolloInterceptor(
        shouldLog = { true },
        isImage = null,
        pluginProvider = { plugin },
    )
}

private fun postRequest(body: String): HttpRequest =
    postRequest(ByteStringHttpBody("application/json", body))

private fun postRequest(body: HttpBody): HttpRequest =
    HttpRequest.Builder(HttpMethod.Post, "https://example.com/graphql")
        .addHeader("Authorization", "Bearer token")
        .body(body)
        .build()

private fun chain(responseBody: String): HttpInterceptorChain = object : HttpInterceptorChain {
    override suspend fun proceed(request: HttpRequest): HttpResponse =
        HttpResponse.Builder(statusCode = 200)
            .addHeader("Content-Type", "application/json")
            .body(Buffer().writeUtf8(responseBody))
            .build()
}

private fun HttpResponse.readBody(): String {
    val source = body!!
    return try {
        source.readUtf8()
    } finally {
        source.close()
    }
}

private class CountingHttpBody(private val payload: String) : HttpBody {
    var writeCount: Int = 0
        private set

    override val contentType: String = "application/json"
    override val contentLength: Long = payload.encodeUtf8().size.toLong()

    override fun writeTo(bufferedSink: BufferedSink) {
        writeCount++
        bufferedSink.writeUtf8(payload)
    }
}

private class RecordingNetworkPlugin : SnapbugNetworkPlugin {
    val requests = mutableListOf<SnapbugNetworkCallRequest>()
    val responses = mutableListOf<SnapbugNetworkCallResponse>()

    override val key: String = "NETWORK"
    override val mocks: Collection<MockNetworkResponse> = emptyList()
    override val badQualityConfig: BadQualityConfig? = null
    override val captureImageBytes: Boolean = true
    override val maxImageBytesSize: Long = 512_000L

    override fun logRequest(request: SnapbugNetworkCallRequest) {
        requests += request
    }

    override fun logResponse(response: SnapbugNetworkCallResponse) {
        responses += response
    }

    override fun snapshot(): String = "[]"

    override suspend fun logWebSocket(event: SnapbugWebSocketEvent) = Unit

    override suspend fun registerWebSocketMockListener(
        id: String,
        listener: SnapbugWebSocketMockListener,
    ) = Unit

    override suspend fun onMessageReceived(method: String, body: String) = Unit

    override suspend fun onConnectedToServer() = Unit
}
