package io.snapbug.sdk.database.room

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker

@OptIn(SnapbugMarker::class)
internal actual class SnapbugRoomDatabaseProviderImpl actual constructor(
    private val context: SnapbugContext,
    paths: List<String>,
) : SnapbugRoomDatabaseProvider {

    actual override fun register() = Unit

    @SnapbugMarker
    actual override fun getAllDataBases(registeredDatabases: List<SnapbugDatabaseModel>): List<SnapbugDatabaseModel> =
        emptyList()
}
