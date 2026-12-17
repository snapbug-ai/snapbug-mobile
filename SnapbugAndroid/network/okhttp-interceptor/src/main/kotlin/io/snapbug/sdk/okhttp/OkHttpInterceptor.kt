@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.okhttp

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.network.core.networkPlugin
import io.snapbug.sdk.network.core.mapper.encodeImageOrNull
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class SnapbugNetworkIsImageParams(
    val request: Request,
    val response: Response,
    val responseContentType: String?,
)

/** The plugin is missing until Snapbug.start() has run. */
private fun startedNetworkPlugin(): SnapbugNetworkPlugin? = runCatching { Snapbug.networkPlugin }.getOrNull()

class SnapbugOkhttpInterceptor internal constructor(
    private val isImage: ((SnapbugNetworkIsImageParams) -> Boolean)?,
    private val shouldLog: (chain: Interceptor.Chain) -> Boolean,
    private val networkPlugin: () -> SnapbugNetworkPlugin?,
) : Interceptor {

    constructor(
        isImage: ((SnapbugNetworkIsImageParams) -> Boolean)? = null,
        shouldLog: (chain: Interceptor.Chain) -> Boolean = { true },
    ) : this(isImage, shouldLog, ::startedNetworkPlugin)

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        // The plugin is missing until Snapbug.start() has run — a request fired before that
        // (from Application.onCreate, say) must still go through, just unlogged.
        val snapbugNetworkPlugin = networkPlugin()

        if (snapbugNetworkPlugin == null || !shouldLog(chain)) {
            // on no op, do not intercept the call, just execute it
            return chain.proceed(chain.request())
        }

        val snapbugCallId = Uuid.random().toString()
        val snapbugNetworkType = "http"

        val request = chain.request()

        val requestedAt = System.currentTimeMillis()

        val requestBody = request.body
        var requestBodyString: String? = null
        var requestSize: Long? = null

        val requestHeadersMap =
            request.headers.toMultimap().mapValues { it.value.joinToString(",") }

        if (requestBody != null) {
            val (bodyString, bodySize) = extractRequestBodyInfo(
                request = request,
                requestHeaders = requestHeadersMap,
            )
            requestBodyString = bodyString
            requestSize = bodySize
        }

        val startTime = System.nanoTime()

        val mockConfig = findMock(
            request = request,
            snapbugNetworkPlugin = snapbugNetworkPlugin,
        )
        val isMocked = mockConfig != null

        val snapbugNetworkRequest = SnapbugNetworkRequest(
            url = request.url.toString(),
            method = request.method,
            startTime = requestedAt,
            headers = requestHeadersMap,
            body = requestBodyString,
            size = requestSize,
            isMocked = isMocked,
        )

        snapbugNetworkPlugin.logRequest(
            SnapbugNetworkCallRequest(
                snapbugCallId = snapbugCallId,
                snapbugNetworkType = snapbugNetworkType,
                isMocked = isMocked,
                request = snapbugNetworkRequest,
            )
        )

        try {
            val response = if (isMocked) {
                executeMock(
                    request = request,
                    mock = mockConfig,
                    requestHeaders = requestHeadersMap
                )
            } else {
                snapbugNetworkPlugin.badQualityConfig?.let { badQualityConfig ->
                    executeBadQuality(
                        badQualityConfig = badQualityConfig,
                        request = request,
                    )
                } ?: run {
                    chain.proceed(request)
                }
            }

            val endTime = System.nanoTime()
            val durationMs: Double = (endTime - startTime) / 1e6

            // The body can only be read once, so it is duplicated for the chain to continue.
            val responseBody = response.body
            var responseBodyString: String? = null
            var responseSize: Long? = null
            val responseContentType: MediaType? = responseBody?.contentType()

            val responseHeadersMap =
                response.headers.toMultimap().mapValues { it.value.joinToString(",") }

            if (responseBody != null) {
                val (bodyString, bodySize) = extractResponseBodyInfo(
                    response = response,
                    responseHeaders = responseHeadersMap,
                )
                responseBodyString = bodyString
                responseSize = bodySize
            }

            val isImage =
                responseContentType?.toString()?.startsWith("image/") == true || (isImage?.invoke(
                    SnapbugNetworkIsImageParams(
                        request = request,
                        response = response,
                        responseContentType = responseContentType?.toString(),
                    )
                ) == true)

            val snapbugCallResponse = SnapbugNetworkResponse(
                httpCode = response.code,
                contentType = responseContentType?.toString(),
                body = responseBodyString.takeUnless { isImage }, // don't send image response bytes
                headers = responseHeadersMap,
                size = responseSize,
                grpcStatus = null,
                error = null,
                // The headers this interceptor was handed, not `response.request`: an interceptor wrapping this one
                // to hide secrets only controls the former, the latter carries whatever went over the wire.
                requestHeaders = requestHeadersMap,
                isImage = isImage,
                imageBase64 = if (isImage) {
                    encodeImageOrNull(
                        bytes = runCatching { response.peekBody(snapbugNetworkPlugin.maxImageBytesSize).bytes() }.getOrNull(),
                        enabled = snapbugNetworkPlugin.captureImageBytes,
                        maxBytes = snapbugNetworkPlugin.maxImageBytesSize,
                    )
                } else null,
            )

            snapbugNetworkPlugin.logResponse(
                SnapbugNetworkCallResponse(
                    snapbugCallId = snapbugCallId,
                    durationMs = durationMs,
                    snapbugNetworkType = snapbugNetworkType,
                    isMocked = isMocked,
                    response = snapbugCallResponse,
                )
            )

            // peekBody returns a copy without consuming the original body, so the
            // response can be returned as-is for the chain to continue.
            return response
        } catch (e: IOException) {
            val endTime = System.nanoTime()
            val durationMs: Double = (endTime - startTime) / 1e6
            val snapbugCallResponse = SnapbugNetworkResponse(
                httpCode = null,
                contentType = null,
                body = null,
                headers = emptyMap(),
                size = null,
                grpcStatus = null,
                error = e.message ?: e.javaClass.simpleName,
                requestHeaders = null,
                isImage = false,
            )

            snapbugNetworkPlugin.logResponse(
                SnapbugNetworkCallResponse(
                    snapbugCallId = snapbugCallId,
                    durationMs = durationMs,
                    snapbugNetworkType = snapbugNetworkType,
                    isMocked = isMocked,
                    response = snapbugCallResponse,
                )
            )
            throw e
        }
    }

}
