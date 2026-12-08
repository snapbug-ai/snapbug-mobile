@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.network.core.mapper

import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Serializable
internal class SnapbugNetworkCallRequestRemote(
    val snapbugCallId: String,
    val snapbugNetworkType: String,
    val isMocked: Boolean,

    val url: String,
    val method: String,
    val startTime: Long,
    val requestBody: String?,
    val requestHeaders: Map<String, String>,
    val requestSize: Long?,
)

internal fun SnapbugNetworkCallRequest.snapbugNetworkCallRequestToJson(): String {
    val remoteModel = SnapbugNetworkCallRequestRemote(
        snapbugCallId = snapbugCallId,
        snapbugNetworkType = snapbugNetworkType,
        isMocked = isMocked,
        url = request.url,
        method = request.method,
        startTime = request.startTime,
        requestBody = request.body,
        requestHeaders = request.headers,
        requestSize = request.size
    )
    return SnapbugEncoder.json.encodeToString(remoteModel)
}

@Serializable
internal class SnapbugNetworkCallResponseRemote(
    val snapbugCallId: String,
    val durationMs: Double,
    val snapbugNetworkType: String,
    val isMocked: Boolean,
    val responseHttpCode: Int?,
    val responseGrpcStatus: String?,
    val responseContentType: String?,
    val responseBody: String?,
    val responseSize: Long?,
    val responseHeaders: Map<String, String>,
    val requestHeaders: Map<String, String>?, // we might receive the request headers later if the interceptor is at first position in the http interceptor chain
    val responseError: String?,
    val isImage: Boolean,
    val imageBase64: String? = null,
)

internal fun SnapbugNetworkCallResponse.snapbugNetworkCallResponseToJson(): String {
    val remoteModel = SnapbugNetworkCallResponseRemote(
        snapbugCallId = snapbugCallId,
        snapbugNetworkType = snapbugNetworkType,
        isMocked = isMocked,
        durationMs = durationMs,
        responseHttpCode = response.httpCode,
        responseGrpcStatus = response.grpcStatus,
        responseContentType = response.contentType,
        responseBody = response.body,
        responseHeaders = response.headers,
        requestHeaders = response.requestHeaders?.takeIf {
            it.isNotEmpty()
        },
        responseSize = response.size,
        isImage = response.isImage,
        imageBase64 = response.imageBase64,
        responseError = response.error,
    )

    return SnapbugEncoder.json.encodeToString(remoteModel)
}

@Serializable
internal class SnapbugWebSocketEventRemote(
    val id: String,
    val event: String,
    val url: String,
    val size: Long,
    val timestamp: Long,
    val message: String?,
    val error: String?,
)

internal fun SnapbugWebSocketEvent.snapbugNetworkWebSocketEventToJson(): String {
    val remoteModel = SnapbugWebSocketEventRemote(
        id = Uuid.random().toString(),
        event = when (event) {
            SnapbugWebSocketEvent.Event.Closed -> "closed"
            SnapbugWebSocketEvent.Event.Closing -> "closing"
            SnapbugWebSocketEvent.Event.Error -> "error"
            SnapbugWebSocketEvent.Event.ReceiveMessage -> "received"
            SnapbugWebSocketEvent.Event.SendMessage -> "sent"
            SnapbugWebSocketEvent.Event.Open -> "open"
        },
        url = websocketUrl,
        size = size,
        timestamp = timeStamp,
        message = message,
        error = error?.message
    )
    return SnapbugEncoder.json.encodeToString(remoteModel)
}