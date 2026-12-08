@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.ktor

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.network.core.mapper.encodeImageOrNull
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import io.snapbug.sdk.network.core.networkPlugin
import io.snapbug.sdk.utils.currentTimeMillis
import io.snapbug.sdk.utils.currentTimeNanos
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentType
import io.ktor.utils.io.toByteArray
import io.ktor.util.AttributeKey
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class SnapbugNetworkIsImageParams(
    val request: HttpRequest,
    val response: HttpResponse,
    val responseContentType: String?,
)

class SnapbugKtorPluginConfig {
    var isImage: ((param: SnapbugNetworkIsImageParams) -> Boolean)? = null
    var shouldLog: ((request: HttpRequestBuilder) -> Boolean) = { true }
}

val SnapbugKtorPlugin = createClientPlugin("SnapbugKtorPlugin", ::SnapbugKtorPluginConfig) {

    val isImageCallback = pluginConfig.isImage
    val shouldLogCallback = pluginConfig.shouldLog

    onRequest { request, _ ->
        val snapbugNetworkPlugin = runCatching { Snapbug.networkPlugin }.getOrNull()

        if (snapbugNetworkPlugin == null || !shouldLogCallback(request)) {
            request.attributes.put(SNAPBUG_SHOULD_LOG, false)
            return@onRequest
        }

        val snapbugCallId = Uuid.random().toString()
        val requestedAt = currentTimeMillis()

        val requestBodyString = extractAndReplaceRequestBody(request)
        val requestSize = requestBodyString?.encodeToByteArray()?.size?.toLong()
        val requestHeadersMap =
            request.headers.entries().associate { it.key to it.value.joinToString(",") }

        val mockConfig = findMock(request, snapbugNetworkPlugin)
        val isMocked = mockConfig != null

        snapbugNetworkPlugin.logRequest(
            SnapbugNetworkCallRequest(
                snapbugCallId = snapbugCallId,
                snapbugNetworkType = "http",
                isMocked = isMocked,
                request = SnapbugNetworkRequest(
                    url = request.url.toString(),
                    method = request.method.value,
                    startTime = requestedAt,
                    headers = requestHeadersMap,
                    body = requestBodyString,
                    size = requestSize,
                    isMocked = isMocked,
                ),
            ),
        )

        request.attributes.put(SNAPBUG_CALL_ID_KEY, snapbugCallId)
        request.attributes.put(SNAPBUG_START_TIME_KEY, currentTimeNanos())
        request.attributes.put(SNAPBUG_IS_MOCKED_KEY, isMocked)
    }

    onResponse { response ->
        val snapbugNetworkPlugin = runCatching { Snapbug.networkPlugin }.getOrNull() ?: return@onResponse

        val call = response.call
        val request = call.request
        val snapbugShouldLog = request.attributes.getOrNull(SNAPBUG_SHOULD_LOG) ?: true
        if (!snapbugShouldLog) return@onResponse

        val snapbugCallId = request.attributes.getOrNull(SNAPBUG_CALL_ID_KEY) ?: return@onResponse
        val startTime = request.attributes.getOrNull(SNAPBUG_START_TIME_KEY) ?: return@onResponse
        val isMocked = request.attributes.getOrNull(SNAPBUG_IS_MOCKED_KEY) ?: false

        val endTime = currentTimeNanos()
        val durationMs = (endTime - startTime) / 1e6

        val originalBodyBytes = response.bodyAsChannel().toByteArray()
        val responseSize = originalBodyBytes.size.toLong()

        val responseHeadersMap = buildMap<String, String> {
            response.headers.forEach { name, values -> put(name, values.joinToString(",")) }
        }
        val contentType = response.contentType()?.toString()

        val requestHeadersMap = buildMap<String, String> {
            request.headers.forEach { name, values -> put(name, values.joinToString(",")) }
        }

        val isImage = contentType?.startsWith("image/") == true || isImageCallback?.invoke(
            SnapbugNetworkIsImageParams(
                request = request,
                response = response,
                responseContentType = contentType,
            ),
        ) == true

        snapbugNetworkPlugin.logResponse(
            SnapbugNetworkCallResponse(
                snapbugCallId = snapbugCallId,
                durationMs = durationMs,
                snapbugNetworkType = "http",
                isMocked = isMocked,
                response = SnapbugNetworkResponse(
                    httpCode = response.status.value,
                    contentType = contentType,
                    body = if (isImage) null else {
                        if (responseHeadersMap.isBrotli()) {
                            decodeNetworkBody(originalBodyBytes, responseHeadersMap)
                        } else {
                            originalBodyBytes.decodeToString()
                        }
                    },
                    headers = responseHeadersMap,
                    size = responseSize,
                    grpcStatus = null,
                    error = null,
                    requestHeaders = requestHeadersMap,
                    isImage = isImage,
                    imageBase64 = if (isImage) {
                        encodeImageOrNull(originalBodyBytes, snapbugNetworkPlugin.captureImageBytes, snapbugNetworkPlugin.maxImageBytesSize)
                    } else null,
                ),
            ),
        )
    }
}

fun HttpClientConfig<*>.snapbugInterceptor() {
    install(SnapbugKtorPlugin)
}

private val SNAPBUG_CALL_ID_KEY = AttributeKey<String>("snapbugCallId")
private val SNAPBUG_START_TIME_KEY = AttributeKey<Long>("snapbugStartTime")
private val SNAPBUG_IS_MOCKED_KEY = AttributeKey<Boolean>("snapbugIsMocked")
private val SNAPBUG_SHOULD_LOG = AttributeKey<Boolean>("snapbugShouldLog")
