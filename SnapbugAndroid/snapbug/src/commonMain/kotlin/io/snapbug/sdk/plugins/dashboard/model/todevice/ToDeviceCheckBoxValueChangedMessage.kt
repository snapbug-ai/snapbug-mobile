package io.snapbug.sdk.plugins.dashboard.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceCheckBoxValueChangedMessage(
    val id: String,
    val value: Boolean,
) {
    companion object {
        fun fromJson(message: String): ToDeviceCheckBoxValueChangedMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString<ToDeviceCheckBoxValueChangedMessage>(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}