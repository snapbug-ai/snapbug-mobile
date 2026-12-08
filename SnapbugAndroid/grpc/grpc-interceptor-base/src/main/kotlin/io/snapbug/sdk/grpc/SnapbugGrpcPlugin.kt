package io.snapbug.sdk.grpc

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import io.snapbug.sdk.network.core.networkPlugin

internal class SnapbugGrpcPlugin {

    fun reportRequest(callId: String, request: SnapbugNetworkRequest) {
        runCatching { Snapbug.networkPlugin }.getOrNull()?.logRequest(
            SnapbugNetworkCallRequest(
                snapbugCallId = callId,
                snapbugNetworkType = "grpc",
                request = request,
                isMocked = false,
            ),
        )
    }

    fun reportResponse(
        callId: String,
        request: SnapbugNetworkRequest,
        response: SnapbugNetworkResponse,
    ) {
        val durationMs = (System.currentTimeMillis() - request.startTime).toDouble()
        runCatching { Snapbug.networkPlugin }.getOrNull()?.logResponse(
            SnapbugNetworkCallResponse(
                snapbugCallId = callId,
                snapbugNetworkType = "grpc",
                response = response,
                durationMs = durationMs,
                isMocked = false,
            ),
        )
    }
}
