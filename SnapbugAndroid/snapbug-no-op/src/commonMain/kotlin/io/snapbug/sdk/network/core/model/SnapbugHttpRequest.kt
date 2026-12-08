package io.snapbug.sdk.network.core.model

data class SnapbugNetworkRequest(
    val url: String,
    val method: String,
    val startTime: Long,
    val headers: Map<String, String>,
    val body: String?,
    val size: Long?,
    val isMocked: Boolean,
)

data class SnapbugNetworkResponse(
    val httpCode: Int?,
    val grpcStatus: String?,
    val contentType: String?,
    val body: String?,
    val size: Long?,
    val headers: Map<String, String>,
    val requestHeaders: Map<String, String>?,
    val error: String?,
    val isImage: Boolean,
    val imageBase64: String? = null,
)
