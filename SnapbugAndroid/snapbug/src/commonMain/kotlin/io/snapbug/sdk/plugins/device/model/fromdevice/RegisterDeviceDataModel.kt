package io.snapbug.sdk.plugins.device.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal class RegisterDeviceDataModel(
    val serial: String,
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString<RegisterDeviceDataModel>(this)
    }
}