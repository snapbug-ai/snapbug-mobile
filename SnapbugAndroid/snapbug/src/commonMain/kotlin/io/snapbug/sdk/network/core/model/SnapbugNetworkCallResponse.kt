package io.snapbug.sdk.network.core.model

data class SnapbugNetworkCallResponse(
    val snapbugCallId: String,
    val response: SnapbugNetworkResponse,
    val durationMs: Double,
    val snapbugNetworkType: String,
    val isMocked: Boolean,
)
