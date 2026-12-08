package io.snapbug.sdk.okhttp

import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.Response.Builder
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.GzipSink
import okio.buffer
import java.io.IOException

internal fun findMock(
    request: Request,
    snapbugNetworkPlugin: SnapbugNetworkPlugin,
): MockNetworkResponse? {
    val url = request.url.toString()
    val method = request.method
    return snapbugNetworkPlugin.mocks.firstOrNull {
        it.expectation.matches(
            url = url,
            method = method
        )
    }
}

@Throws(IOException::class)
internal fun executeMock(
    request: Request,
    requestHeaders: Map<String, String>,
    mock: MockNetworkResponse
): Response {
    if (mock.response.delay > 0) {
        try {
            Thread.sleep(mock.response.delay)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    when (val response = mock.response) {
        is MockNetworkResponse.Response.Body -> {
            val mediaType = response.mediaType.toMediaTypeOrNull()
            var bodyBytes = response.body.toByteArray()

            // Serve the mock the way a real server would: compressed when the client accepts
            // gzip, and then labelled as such — without Content-Encoding OkHttp does not
            // inflate it and the app reads raw gzip bytes. A mock that already declares its own
            // Content-Encoding is left alone.
            val acceptsGzip = requestHeaders.entries.any { (name, value) ->
                name.equals("Accept-Encoding", ignoreCase = true) && value.contains("gzip", ignoreCase = true)
            }
            val declaresEncoding = response.headers.keys.any { it.equals("Content-Encoding", ignoreCase = true) }
            val isGzipped = acceptsGzip && !declaresEncoding

            if (isGzipped) {
                val buffer = Buffer()
                GzipSink(buffer).buffer().use { gzipSink ->
                    gzipSink.write(bodyBytes)
                }
                bodyBytes = buffer.readByteArray()
            }

            val body = bodyBytes.toResponseBody(mediaType)

            return Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .message(getHttpMessage(response.httpCode))
                .code(response.httpCode)
                .body(body)
                .apply {
                    response.headers.forEach { (name, value) ->
                        addHeader(name, value)
                    }
                    if (isGzipped) header("Content-Encoding", "gzip")
                }
                .build()
        }

        is MockNetworkResponse.Response.ErrorThrow -> {
            val error = response.generate()
            if (error is IOException) {
                throw error //okhttp accepts only IOException
            } else if (error is Throwable) {
                throw IOException(error)
            } else {
                throw IOException("Unknown snapbug/mock error type")
            }
        }
    }
}