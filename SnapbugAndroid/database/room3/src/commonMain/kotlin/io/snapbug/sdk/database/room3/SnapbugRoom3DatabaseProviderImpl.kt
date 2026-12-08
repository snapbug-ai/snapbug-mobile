package io.snapbug.sdk.database.room3

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.database.core.databasePlugin
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker

interface SnapbugRoom3DatabaseProvider : SnapbugDatabaseProvider {

    fun register()

}

@OptIn(SnapbugMarker::class)
internal expect class SnapbugRoom3DatabaseProviderImpl(
    context: SnapbugContext,
    paths: List<String>
) : SnapbugRoom3DatabaseProvider {
    override fun register()
    override fun getAllDataBases(registeredDatabases: List<SnapbugDatabaseModel>): List<SnapbugDatabaseModel>
}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.databaseRoom3: SnapbugRoom3DatabaseProvider
    get() = databasePlugin.providers
        .firstNotNullOfOrNull { it as? SnapbugRoom3DatabaseProvider }
        ?: error("Room3 database provider not initialized")