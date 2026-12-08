package io.snapbug.sdk.plugins.files.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceGetFileMessage(
    val requestId: String,
    val path: String,
) {
    companion object {
        fun fromJson(message: String): ToDeviceGetFileMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceGetFileMessage>(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}