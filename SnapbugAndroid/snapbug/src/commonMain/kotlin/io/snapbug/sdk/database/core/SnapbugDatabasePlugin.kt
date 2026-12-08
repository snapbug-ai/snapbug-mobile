package io.snapbug.sdk.database.core

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized

interface SnapbugDatabasePlugin : SnapbugPlugin {

    @SnapbugMarker
    val providers: List<SnapbugDatabaseProvider>

    fun register(snapbugDatabaseModel: SnapbugDatabaseModel)

    fun logQuery(dbName: String, sqlQuery: String, bindArgs: List<Any?>)

}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.databasePlugin: SnapbugDatabasePlugin
    get() = SnapbugDatabasePluginImpl.plugin ?: pluginNotInitialized("Database")