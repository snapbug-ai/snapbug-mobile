package io.snapbug.sdk.database.room.extensions

import androidx.room.RoomDatabase
import java.util.concurrent.Executor
import java.util.concurrent.Executors

inline fun <reified T : RoomDatabase> RoomDatabase.Builder<T>.snapbugLogs(
    name: String? = T::class.simpleName,
    executor: Executor = Executors.newSingleThreadExecutor(),
    queryCallback: RoomDatabase.QueryCallback? = null,
): RoomDatabase.Builder<T> = this
