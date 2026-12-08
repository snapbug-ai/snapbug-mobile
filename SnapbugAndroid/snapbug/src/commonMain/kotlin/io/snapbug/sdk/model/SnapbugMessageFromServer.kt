package io.snapbug.sdk.model

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

internal fun snapbugMessageFromServerFromJson(
    message: String,
): SnapbugMessageFromServer? {
    return try {
        SnapbugEncoder.json.decodeFromString<SnapbugMessageFromServer>(message)
    } catch (t: Throwable) {
        SnapbugLogger.logError("parsing issue", t)
        null
    }
}

@Serializable
internal data class SnapbugMessageFromServer(
    val plugin: String,
    val method: String,
    val body: String,
)