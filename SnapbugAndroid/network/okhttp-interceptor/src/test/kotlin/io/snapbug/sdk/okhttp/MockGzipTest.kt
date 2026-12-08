package io.snapbug.sdk.okhttp

import io.snapbug.sdk.network.core.model.MockNetworkResponse
import okhttp3.Request
import okio.Buffer
import okio.GzipSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MockGzipTest {

    private val request = Request.Builder().url("https://api.test/users").build()

    private fun mock(headers: Map<String, String> = emptyMap()) = MockNetworkResponse(
        expectation = MockNetworkResponse.Expectation(urlPattern = ".*", method = "*"),
        response = MockNetworkResponse.Response.Body(
            httpCode = 200,
            body = """{"id":1}""",
            delay = 0,
            mediaType = "application/json",
            headers = headers,
        ),
    )

    @Test
    fun gzipsAndLabelsTheBodyWhenTheClientAcceptsGzip() {
        val response = executeMock(
            request = request,
            requestHeaders = mapOf("accept-encoding" to "gzip, deflate, br"),
            mock = mock(),
        )

        assertEquals("gzip", response.header("Content-Encoding"))
        val inflated = Buffer().apply {
            GzipSource(Buffer().write(response.body!!.bytes())).use { writeAll(it) }
        }.readUtf8()
        assertEquals("""{"id":1}""", inflated)
    }

    @Test
    fun servesPlainBodyWhenTheClientDoesNotAcceptGzip() {
        val response = executeMock(request = request, requestHeaders = emptyMap(), mock = mock())

        assertNull(response.header("Content-Encoding"))
        assertEquals("""{"id":1}""", response.body!!.string())
    }

    @Test
    fun leavesAMockThatDeclaresItsOwnEncodingUntouched() {
        val response = executeMock(
            request = request,
            requestHeaders = mapOf("Accept-Encoding" to "gzip"),
            mock = mock(headers = mapOf("Content-Encoding" to "identity")),
        )

        assertEquals("identity", response.header("Content-Encoding"))
        assertEquals("""{"id":1}""", response.body!!.string())
    }
}
