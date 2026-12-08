package io.snapbug.sdk.database.room

import io.snapbug.sdk.database.core.SnapbugDatabaseConfig

class SnapbugRoomDatabaseConfig internal constructor() {
    fun path(path: String) = Unit
}

fun SnapbugDatabaseConfig.room(block: SnapbugRoomDatabaseConfig.() -> Unit = {}) {
    SnapbugRoomDatabaseConfig().apply(block)
}

fun snapbugRegisterDatabase(displayName: String, database: Any) {
    // no op
}

fun snapbugRegisterDatabase(displayName: String, openHelper: Any, dummy: Boolean = true) {
    // no op
}

fun snapbugLogDatabaseQuery(databaseName: String, sqlQuery: String, bindArgs: List<Any?>) {
    // no op
}
