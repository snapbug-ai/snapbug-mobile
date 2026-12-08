package io.snapbug.sdk.plugins.logs

import kotlinx.serialization.Serializable

@Serializable
internal data class LogEntryData(
    val level: String,
    val tag: String,
    val message: String,
    val timestamp: Long,
    val pid: Int,
)
