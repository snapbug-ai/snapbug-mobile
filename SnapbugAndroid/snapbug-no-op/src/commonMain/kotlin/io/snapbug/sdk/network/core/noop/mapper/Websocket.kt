package io.snapbug.sdk.network.core.noop.mapper

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal class WebSocketMockMessage(
    val id: String,
    val message: String,
)

internal fun webSocketIdsToJsonArray(ids: Collection<String>): String {
    return SnapbugEncoder.json.encodeToString(ids)
}

internal fun parseWebSocketMockMessage(jsonString: String): WebSocketMockMessage? {
    try {
        return SnapbugEncoder.json.decodeFromString<WebSocketMockMessage>(jsonString)
    } catch (t: Throwable) {
        SnapbugLogger.logError(t.message ?: "mock wesocket network parsing issue", t)
    }
    return null
}