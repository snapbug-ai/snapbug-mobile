package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.Serializable

@Serializable
data class BuildData(
    val id: String,
    val title: String,
    val timestamp: String,
    val branch: String,
    val status: String,
    val preview: String,
)

@Serializable
data class BuildDetailData(
    val id: String,
    val title: String,
    val timestamp: String,
    val branch: String,
    val status: String,
    val changelog: String? = null,
    val artifactUrl: String? = null,
    val commitHash: String? = null,
    val duration: String? = null,
)

@Serializable
internal data class BuildsResponseBody(
    val builds: List<BuildData>,
)

@Serializable
internal data class BuildDetailRequestBody(
    val id: String,
)
