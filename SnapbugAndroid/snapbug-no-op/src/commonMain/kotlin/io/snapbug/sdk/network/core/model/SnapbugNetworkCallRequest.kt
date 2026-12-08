package io.snapbug.sdk.network.core.model

data class SnapbugNetworkCallRequest(
    val snapbugCallId: String,
    val request: SnapbugNetworkRequest,
    val snapbugNetworkType: String,
    val isMocked: Boolean,
)
