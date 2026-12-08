package io.snapbug.sdk.plugins.database.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class QueryResultDataModel(
    val requestId: String,
    val result: String,
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString<QueryResultDataModel>(this)
    }
}