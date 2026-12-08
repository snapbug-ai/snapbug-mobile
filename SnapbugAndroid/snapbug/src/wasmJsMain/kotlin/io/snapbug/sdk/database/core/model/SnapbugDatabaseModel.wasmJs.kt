package io.snapbug.sdk.database.core.model

import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteSqlResponse

actual fun openDbAndExecuteQuery(
    path: String,
    query: String
): DatabaseExecuteSqlResponse {
    return DatabaseExecuteSqlResponse.Error(
        message = "SQLite is not supported on WasmJS yet",
        originalSql = query
    )
}
