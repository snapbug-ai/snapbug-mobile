package io.snapbug.sdk.plugins.sharedprefs.model.todevice

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable

@Serializable
internal data class ToDeviceGetSharedPrefsMessage(
    val requestId: String,
) {
    companion object {
        fun fromJson(message: String): ToDeviceGetSharedPrefsMessage? {
            return try {
                SnapbugEncoder.json.decodeFromString(message)
            } catch (t: Throwable) {
                SnapbugLogger.logError("parsing issue", t)
                null
            }
        }
    }
}