package io.snapbug.sdk.plugins.database.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class DatabaseQueryMessage(
    val query: String,
    val requestId: String,
    val database: String,
) {
    companion object {
        fun fromJson(message: String): DatabaseQueryMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<DatabaseQueryMessage>(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}