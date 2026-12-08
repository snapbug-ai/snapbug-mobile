package io.snapbug.sdk.plugins.database.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class DeviceDataBaseDataModel(
    val id: String,
    val name: String,
)

internal fun listDeviceDataBaseDataModelToJson(items: List<DeviceDataBaseDataModel>) : String {
    return SnapbugEncoder.json.encodeToString(items)
}