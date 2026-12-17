package io.snapbug.sdk.okhttp

import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import okhttp3.Connection
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapbugOkhttpInterceptorTest {

    /**
     * The SDK is initialised in `Activity.onCreate`, but an app can fire a request before
     * that (a token refresh from `Application.onCreate`, for instance). The interceptor must
     * let such a call through instead of failing it.
     */
    @Test
    fun `proceeds when the SDK has not been started yet`() {
        val chain = FakeChain(Request.Builder().url("https://example.com/graphql").build())

        val response = SnapbugOkhttpInterceptor().intercept(chain)

        assertTrue("the request must reach the network", chain.proceeded)
        assertEquals(200, response.code)
    }

    /**
     * Apps hide secrets by handing this interceptor a masked copy of the request while the network gets
     * the original. The response then carries the original request, so recording its headers would leak
     * the very values the app masked.
     */
    @Test
    fun `records the request headers it was handed, not the ones on the response`() {
        val plugin = RecordingNetworkPlugin()
        val shown = Request.Builder().url("https://example.com/").header("Authorization", "******").build()
        val sent = shown.newBuilder().header("Authorization", "Bearer real-token").build()

        SnapbugOkhttpInterceptor(isImage = null, shouldLog = { true }, networkPlugin = { plugin })
            .intercept(FakeChain(shown, sentInstead = sent))

        assertEquals("******", plugin.responses.single().response.requestHeaders?.get("authorization"))
        assertEquals("******", plugin.requests.single().request.headers["authorization"])
    }

    private class RecordingNetworkPlugin : SnapbugNetworkPlugin {
        val requests = mutableListOf<SnapbugNetworkCallRequest>()
        val responses = mutableListOf<SnapbugNetworkCallResponse>()

        override val key: String = "network"
        override val mocks: Collection<MockNetworkResponse> = emptyList()
        override val badQualityConfig: BadQualityConfig? = null
        override val captureImageBytes: Boolean = false
        override val maxImageBytesSize: Long = 0
        override fun logRequest(request: SnapbugNetworkCallRequest) { requests += request }
        override fun logResponse(response: SnapbugNetworkCallResponse) { responses += response }
        override fun snapshot(): String = "[]"
        override suspend fun logWebSocket(event: SnapbugWebSocketEvent) = Unit
        override suspend fun registerWebSocketMockListener(id: String, listener: SnapbugWebSocketMockListener) = Unit
        override suspend fun onMessageReceived(method: String, body: String) = Unit
        override suspend fun onConnectedToServer() = Unit
    }

    private class FakeChain(
        private val request: Request,
        private val sentInstead: Request? = null,
    ) : Interceptor.Chain {
        var proceeded: Boolean = false
            private set

        override fun request(): Request = request

        override fun proceed(request: Request): Response {
            proceeded = true
            return Response.Builder()
                .request(sentInstead ?: request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody(null))
                .build()
        }

        override fun connection(): Connection? = null
        override fun call(): Call = OkHttpClient().newCall(request)
        override fun connectTimeoutMillis(): Int = 0
        override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        override fun readTimeoutMillis(): Int = 0
        override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 0
        override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
    }
}
