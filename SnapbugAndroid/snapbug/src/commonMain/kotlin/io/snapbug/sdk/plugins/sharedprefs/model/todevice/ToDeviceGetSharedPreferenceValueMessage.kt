package io.snapbug.sdk.plugins.sharedprefs.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceGetSharedPreferenceValueMessage(
    val requestId: String,
    val sharedPreferenceName: String,
) {
    companion object {
        fun fromJson(message: String): ToDeviceGetSharedPreferenceValueMessage? {
            return try {
                return SnapbugEncoder.json.decodeFromString(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}