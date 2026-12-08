package io.snapbug.sdk.plugins.files.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceDeleteFolderContentMessage(
    val requestId: String,
    val path: String,
    val isConstantPath: Boolean, // ex: context.files / context.caches
) {
    companion object {
        fun fromJson(message: String): ToDeviceDeleteFolderContentMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceDeleteFolderContentMessage>(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}

