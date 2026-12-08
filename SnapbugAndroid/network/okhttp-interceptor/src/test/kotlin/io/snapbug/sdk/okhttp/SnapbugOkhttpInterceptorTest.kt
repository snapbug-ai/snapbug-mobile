package io.snapbug.sdk.okhttp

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

    private class FakeChain(private val request: Request) : Interceptor.Chain {
        var proceeded: Boolean = false
            private set

        override fun request(): Request = request

        override fun proceed(request: Request): Response {
            proceeded = true
            return Response.Builder()
                .request(request)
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
