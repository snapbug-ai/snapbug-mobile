package io.snapbug.sdk.plugins.dashboard.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceSubmittedFormMessage(
    val id: String,
    val values: Map<String, String>
) {
    companion object {
        fun fromJson(message: String): ToDeviceSubmittedFormMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceSubmittedFormMessage>(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}
