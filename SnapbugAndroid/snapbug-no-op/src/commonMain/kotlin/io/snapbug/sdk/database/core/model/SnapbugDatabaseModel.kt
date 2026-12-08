package io.snapbug.sdk.database.core.model

import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteResponse
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteSqlResponse

interface SnapbugDatabaseModel {
    val id: String
    val displayName: String

    suspend fun executeQuery(query: String): DatabaseExecuteResponse
}

data class SnapbugFileDatabaseModel(
    override val id: String,
    override val displayName: String,
    val absolutePath: String,
) : SnapbugDatabaseModel {
    override suspend fun executeQuery(query: String): DatabaseExecuteResponse =
        DatabaseExecuteSqlResponse.Error(message = "No-op database", originalSql = query)
}
