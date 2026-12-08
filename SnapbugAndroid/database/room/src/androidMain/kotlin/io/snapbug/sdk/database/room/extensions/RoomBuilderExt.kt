package io.snapbug.sdk.database.room.extensions

import androidx.room.RoomDatabase
import androidx.room.RoomDatabase.QueryCallback
import io.snapbug.sdk.database.room.snapbugLogDatabaseQuery
import java.util.concurrent.Executor
import java.util.concurrent.Executors

inline fun <reified T : RoomDatabase> RoomDatabase.Builder<T>.snapbugLogs(
    name: String? = T::class.simpleName,
    executor: Executor = Executors.newSingleThreadExecutor(),
    queryCallback: QueryCallback? = null
): RoomDatabase.Builder<T> {
    return setQueryCallback(
        queryCallback = { sqlQuery, bindArgs ->
            snapbugLogDatabaseQuery(
                databaseName = name ?: "database",
                sqlQuery = sqlQuery,
                bindArgs = bindArgs
            )
            queryCallback?.onQuery(sqlQuery, bindArgs)
        },
        executor = executor
    )
}