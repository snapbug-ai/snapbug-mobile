package io.snapbug.sdk.plugins.database.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

@Serializable
internal sealed interface DatabaseExecuteSqlResponse {

    @Serializable
    class Select(
        val columns: List<String>,
        val values: List<List<String?>>
    ) : DatabaseExecuteSqlResponse

    @Serializable
    class Insert(
        val insertedId: Long
    ) : DatabaseExecuteSqlResponse

    @Serializable
    class UpdateDelete(
        val affectedCount: Int
    ) : DatabaseExecuteSqlResponse

    // Statements without a result set (CREATE TABLE, DROP TABLE, etc.)
    @Serializable
    object RawSuccess : DatabaseExecuteSqlResponse

    @Serializable
    class Error(
        val message: String,
        val originalSql: String,
    ) : DatabaseExecuteSqlResponse
}

internal fun DatabaseExecuteSqlResponse.toJson(): String {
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
        put("body", thisAsJson.toString()) // The inspector expects the body as a JSON string, not an object
    }.toString()
}

