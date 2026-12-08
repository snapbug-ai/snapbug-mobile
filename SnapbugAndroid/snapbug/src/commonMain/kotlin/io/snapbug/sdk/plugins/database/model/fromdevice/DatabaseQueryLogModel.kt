package io.snapbug.sdk.plugins.database.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class DatabaseQueryLogModel(
    val dbName: String,
    val sqlQuery: String,
    val bindArgs: List<String>?,
    val timestamp: Long,
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString<DatabaseQueryLogModel>(this)
    }

    companion object {
        fun fromJson(json: String): DatabaseQueryLogModel {
            return SnapbugEncoder.json.decodeFromString<DatabaseQueryLogModel>(json)
        }
    }
}
