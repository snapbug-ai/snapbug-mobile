package io.snapbug.sdk.database.core.model.fromdevice.sql

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class DeviceDataBaseDataModel(
    val id: String,
    val name: String
)

fun listDeviceDataBaseDataModelToJson(items: List<DeviceDataBaseDataModel>) : String {
    return SnapbugEncoder.json.encodeToString(items)
}
