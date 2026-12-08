package io.snapbug.sdk.database.room3

import io.snapbug.sdk.database.core.SnapbugDatabaseConfig

class SnapbugRoom3DatabaseConfig internal constructor() {
    fun path(path: String) = Unit
}

fun SnapbugDatabaseConfig.room(block: SnapbugRoom3DatabaseConfig.() -> Unit = {}) {
    SnapbugRoom3DatabaseConfig().apply(block)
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
