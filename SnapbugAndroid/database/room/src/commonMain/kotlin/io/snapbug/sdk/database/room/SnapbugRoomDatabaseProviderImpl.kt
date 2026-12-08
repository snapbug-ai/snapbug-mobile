package io.snapbug.sdk.database.room

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.database.core.databasePlugin
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker

interface SnapbugRoomDatabaseProvider : SnapbugDatabaseProvider {

    fun register()

}

@OptIn(SnapbugMarker::class)
internal expect class SnapbugRoomDatabaseProviderImpl(
    context: SnapbugContext,
    paths: List<String>
) : SnapbugRoomDatabaseProvider {
    override fun register()
    override fun getAllDataBases(registeredDatabases: List<SnapbugDatabaseModel>): List<SnapbugDatabaseModel>
}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.databaseRoom: SnapbugRoomDatabaseProvider
    get() = databasePlugin.providers
        .firstNotNullOfOrNull { it as? SnapbugRoomDatabaseProvider }
        ?: error("Room database provider not initialized")