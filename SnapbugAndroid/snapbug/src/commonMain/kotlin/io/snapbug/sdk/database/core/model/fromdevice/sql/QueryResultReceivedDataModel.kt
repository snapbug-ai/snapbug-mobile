package io.snapbug.sdk.database.core.model.fromdevice.sql

import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class QueryResultDataModel(
    val requestId: String,
    val result: String
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString<QueryResultDataModel>(this)
    }
}
