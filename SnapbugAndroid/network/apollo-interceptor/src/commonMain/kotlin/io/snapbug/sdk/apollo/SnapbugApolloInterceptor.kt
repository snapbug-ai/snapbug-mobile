@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.apollo

import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.http.ByteStringHttpBody
import com.apollographql.apollo.api.http.HttpRequest
import com.apollographql.apollo.api.http.HttpResponse
import com.apollographql.apollo.network.http.HttpInterceptor
import com.apollographql.apollo.network.http.HttpInterceptorChain
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.mapper.encodeImageOrNull
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import io.snapbug.sdk.network.core.networkPlugin
import io.snapbug.sdk.utils.currentTimeMillis
import io.snapbug.sdk.utils.currentTimeNanos
import okio.Buffer
import okio.BufferedSource
import okio.ByteString
import okio.Source
import okio.Timeout
import okio.buffer
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Bodies larger than this are reported by size only: a GraphQL file upload must not be
 * pulled into memory just to be logged.
 */
internal const val SNAPBUG_APOLLO_MAX_BODY_BYTES: Long = 512_000L

// Top-level rather than a lambda in the delegating constructor: under language 2.1 (the SDK's
// consumer floor) `Snapbug` there resolves through the not-yet-initialized instance.
private fun installedNetworkPlugin(): SnapbugNetworkPlugin? = runCatching { Snapbug.networkPlugin }.getOrNull()

/**
 * Logs Apollo GraphQL traffic into the Snapbug inspector's Network tab.
 *
 * Works on every Apollo Kotlin target (Android, iOS, JVM, JS) because it plugs into the
 * multiplatform [HttpInterceptor] API rather than into a platform HTTP engine — unlike
 * `SnapbugOkhttpInterceptor`, which only covers Android/OkHttp.
 *
 * ```kotlin
 * ApolloClient.Builder()
 *     .serverUrl(url)
 *     .addHttpInterceptor(authInterceptor)
 *     .addHttpInterceptor(SnapbugApolloInterceptor()) // last: sees headers added above
 *     .build()
 * ```
 *
 * Add it **last**, so that headers written by interceptors above it (auth tokens, tracing
 * ids) are part of the logged request.
 *
 * The response body is wrapped rather than consumed, so streaming responses (`@defer`,
 * multipart subscriptions) keep streaming; the call is reported once the body ends.
 *
 * Network mocking and bad-quality simulation are not applied to Apollo traffic — those
 * stay with the OkHttp and Ktor interceptors.
 *
 * @param shouldLog decides per request whether it is reported at all.
 * @param isImage marks responses whose body is an image, on top of an image content type.
 */
class SnapbugApolloInterceptor internal constructor(
    private val shouldLog: (request: HttpRequest) -> Boolean,
    private val isImage: ((request: HttpRequest, response: HttpResponse) -> Boolean)?,
    private val pluginProvider: () -> SnapbugNetworkPlugin?,
) : HttpInterceptor {

    constructor(
        shouldLog: (request: HttpRequest) -> Boolean = { true },
        isImage: ((request: HttpRequest, response: HttpResponse) -> Boolean)? = null,
    ) : this(
        shouldLog = shouldLog,
        isImage = isImage,
        pluginProvider = ::installedNetworkPlugin,
    )

    override suspend fun intercept(
        request: HttpRequest,
        chain: HttpInterceptorChain,
    ): HttpResponse {
        val plugin = pluginProvider()
        if (plugin == null || !shouldLog(request)) return chain.proceed(request)

        val callId = Uuid.random().toString()
        val requestedAt = currentTimeMillis()
        val startTime = currentTimeNanos()

        val requestHeaders = request.headers.associate { it.name to it.value }
        val body = request.body
        val capturedBody = body?.let { captureRequestBody(it) }
        val capturedBytes = capturedBody?.bytes

        // The body was consumed into memory above, so hand the chain a replayable copy.
        val outgoingRequest = if (body != null && capturedBytes != null) {
            request.newBuilder()
                .body(ByteStringHttpBody(body.contentType, capturedBytes))
                .build()
        } else {
            request
        }

        plugin.logRequest(
            SnapbugNetworkCallRequest(
                snapbugCallId = callId,
                snapbugNetworkType = SNAPBUG_NETWORK_TYPE,
                isMocked = false,
                request = SnapbugNetworkRequest(
                    url = request.url,
                    method = request.method.name.uppercase(),
                    startTime = requestedAt,
                    headers = requestHeaders,
                    body = capturedBytes?.utf8(),
                    size = capturedBody?.size,
                    isMocked = false,
                ),
            ),
        )

        val response = try {
            chain.proceed(outgoingRequest)
        } catch (t: Throwable) {
            plugin.logFailure(callId, startTime, t)
            throw t
        }

        val responseHeaders = response.headers.associate { it.name to it.value }
        val contentType = responseHeaders.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value
        val image = contentType?.startsWith("image/") == true ||
            isImage?.invoke(request, response) == true

        val responseBody = response.body
        if (responseBody == null) {
            plugin.logSuccess(
                callId = callId,
                startTime = startTime,
                statusCode = response.statusCode,
                contentType = contentType,
                responseHeaders = responseHeaders,
                requestHeaders = requestHeaders,
                bodyBytes = null,
                size = 0L,
                isImage = image,
            )
            return response
        }

        val loggingSource = SnapbugCapturingSource(
            delegate = responseBody,
            maxBytes = SNAPBUG_APOLLO_MAX_BODY_BYTES,
        ) { bytes, totalSize ->
            plugin.logSuccess(
                callId = callId,
                startTime = startTime,
                statusCode = response.statusCode,
                contentType = contentType,
                responseHeaders = responseHeaders,
                requestHeaders = requestHeaders,
                bodyBytes = bytes,
                size = totalSize,
                isImage = image,
            )
        }

        return HttpResponse.Builder(statusCode = response.statusCode)
            .body(loggingSource.buffer())
            .addHeaders(response.headers)
            .build()
    }
}

/** Installs [SnapbugApolloInterceptor] as the last HTTP interceptor of this builder. */
fun ApolloClient.Builder.snapbugInterceptor(): ApolloClient.Builder =
    addHttpInterceptor(SnapbugApolloInterceptor())

private const val SNAPBUG_NETWORK_TYPE = "http"

internal class CapturedBody(val bytes: ByteString?, val size: Long?)

private fun captureRequestBody(body: com.apollographql.apollo.api.http.HttpBody): CapturedBody {
    val declaredLength = body.contentLength
    if (declaredLength > SNAPBUG_APOLLO_MAX_BODY_BYTES) {
        // Too big to log — report the size and leave the original body untouched.
        return CapturedBody(bytes = null, size = declaredLength)
    }
    return runCatching {
        val buffer = Buffer()
        body.writeTo(buffer)
        val bytes = buffer.readByteString()
        CapturedBody(bytes = bytes, size = bytes.size.toLong())
    }.getOrElse {
        CapturedBody(bytes = null, size = declaredLength.takeIf { length -> length >= 0 })
    }
}

private fun SnapbugNetworkPlugin.logFailure(callId: String, startTime: Long, error: Throwable) {
    logResponse(
        SnapbugNetworkCallResponse(
            snapbugCallId = callId,
            durationMs = (currentTimeNanos() - startTime) / 1e6,
            snapbugNetworkType = SNAPBUG_NETWORK_TYPE,
            isMocked = false,
            response = SnapbugNetworkResponse(
                httpCode = null,
                grpcStatus = null,
                contentType = null,
                body = null,
                size = null,
                headers = emptyMap(),
                requestHeaders = null,
                error = error.message ?: error::class.simpleName,
                isImage = false,
            ),
        ),
    )
}

private fun SnapbugNetworkPlugin.logSuccess(
    callId: String,
    startTime: Long,
    statusCode: Int,
    contentType: String?,
    responseHeaders: Map<String, String>,
    requestHeaders: Map<String, String>,
    bodyBytes: ByteString?,
    size: Long,
    isImage: Boolean,
) {
    logResponse(
        SnapbugNetworkCallResponse(
            snapbugCallId = callId,
            durationMs = (currentTimeNanos() - startTime) / 1e6,
            snapbugNetworkType = SNAPBUG_NETWORK_TYPE,
            isMocked = false,
            response = SnapbugNetworkResponse(
                httpCode = statusCode,
                grpcStatus = null,
                contentType = contentType,
                body = if (isImage) null else bodyBytes?.utf8(),
                size = size,
                headers = responseHeaders,
                requestHeaders = requestHeaders,
                error = null,
                isImage = isImage,
                imageBase64 = if (isImage) {
                    encodeImageOrNull(
                        bytes = bodyBytes?.toByteArray(),
                        enabled = captureImageBytes,
                        maxBytes = maxImageBytesSize,
                    )
                } else {
                    null
                },
            ),
        ),
    )
}

/**
 * Passes the response body through untouched while keeping a copy of the first [maxBytes]
 * for the inspector. [onComplete] fires exactly once — at the end of the body or when the
 * caller closes it early — and carries the full byte count, truncated copy or not.
 */
internal class SnapbugCapturingSource(
    private val delegate: BufferedSource,
    private val maxBytes: Long,
    private val onComplete: (bytes: ByteString, totalSize: Long) -> Unit,
) : Source {

    private val captured = Buffer()
    private var totalSize = 0L
    private var completed = false

    override fun read(sink: Buffer, byteCount: Long): Long {
        val read = try {
            delegate.read(sink, byteCount)
        } catch (t: Throwable) {
            complete()
            throw t
        }
        if (read == -1L) {
            complete()
            return -1L
        }
        totalSize += read
        val room = maxBytes - captured.size
        if (room > 0) {
            sink.copyTo(captured, sink.size - read, minOf(read, room))
        }
        return read
    }

    override fun close() {
        try {
            complete()
        } finally {
            delegate.close()
        }
    }

    override fun timeout(): Timeout = delegate.timeout()

    private fun complete() {
        if (completed) return
        completed = true
        onComplete(captured.readByteString(), totalSize)
    }
}
