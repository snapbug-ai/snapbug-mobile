package io.snapbug.sdk.plugins.dashboard.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceSubmittedTextFieldMessage(
    val id: String,
    val value: String,
) {
    companion object {
        fun fromJson(message: String): ToDeviceSubmittedTextFieldMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceSubmittedTextFieldMessage>(message)
            }  catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}