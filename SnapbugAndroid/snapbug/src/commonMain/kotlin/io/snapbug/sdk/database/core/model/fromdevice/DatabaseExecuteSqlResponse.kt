package io.snapbug.sdk.database.core.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

@Serializable
sealed interface DatabaseExecuteSqlResponse : DatabaseExecuteResponse {

    @Serializable
    @SerialName("SELECT")
    class Select(
        val columns: List<String>,
        val values: List<List<String?>>
    ) : DatabaseExecuteSqlResponse

    @Serializable
    @SerialName("INSERT")
    class Insert(
        val insertedId: Long
    ) : DatabaseExecuteSqlResponse

    @Serializable
    @SerialName("UPDATE_DELETE")
    class UpdateDelete(
        val affectedCount: Int
    ) : DatabaseExecuteSqlResponse

    // Statements with no result set (CREATE TABLE, DROP TABLE, etc.)
    @Serializable
    @SerialName("RAW_SUCCESS")
    object RawSuccess : DatabaseExecuteSqlResponse

    @Serializable
    @SerialName("ERROR")
    class Error(
        val message: String = "",
        val originalSql: String = "",   // SQL query that caused the error (optional)
    ) : DatabaseExecuteSqlResponse
}

fun DatabaseExecuteSqlResponse.toJson(): String {
    val jsonEncoder = SnapbugEncoder.json
    val thisAsJson = jsonEncoder.encodeToJsonElement(this)

    val type = when (this) {
        is DatabaseExecuteSqlResponse.Error -> "Error"
        is DatabaseExecuteSqlResponse.Insert -> "Insert"
        DatabaseExecuteSqlResponse.RawSuccess -> "RawSuccess"
        is DatabaseExecuteSqlResponse.Select -> "Select"
        is DatabaseExecuteSqlResponse.UpdateDelete -> "UpdateDelete"
    }

    return buildJsonObject {
        put("type", type)
        put(
            "body",
            thisAsJson.toString()
        ) // the inspector expects the JSON as a string here
    }.toString()
}
