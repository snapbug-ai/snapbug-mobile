package io.snapbug.sdk.database.core.model.fromdevice.sql

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Serializable
data class DatabaseQueryLogModel(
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
