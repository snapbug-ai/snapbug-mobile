package io.snapbug.sdk.database.room3

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.database.core.databasePlugin
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker

@OptIn(markerClass = [SnapbugMarker::class])
internal actual class SnapbugRoom3DatabaseProviderImpl actual constructor(
    private val context: SnapbugContext,
    paths: List<String>
) : SnapbugRoom3DatabaseProvider {

    actual override fun register() {
        val databases = getAllDataBases(emptyList())
        databases.forEach { Snapbug.databasePlugin.register(it) }
    }

    @SnapbugMarker
    actual override fun getAllDataBases(registeredDatabases: List<SnapbugDatabaseModel>): List<SnapbugDatabaseModel> {
        return emptyList()
    }
}
