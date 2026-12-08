package io.snapbug.sdk.plugins.files.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceGetFilesMessage(
    val requestId: String,
    val path: String,
    val isConstantPath: Boolean, // ex: context.files / context.caches
    val withFoldersSize: Boolean = false,
) {
    companion object {
        fun fromJson(message: String): ToDeviceGetFilesMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceGetFilesMessage>(message)

            }  catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}


