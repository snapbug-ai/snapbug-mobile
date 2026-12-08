package io.snapbug.sdk.database.core.datasource

import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker

interface SnapbugDatabaseProvider {

    @SnapbugMarker
    fun getAllDataBases(
        registeredDatabases: List<SnapbugDatabaseModel>
    ): List<SnapbugDatabaseModel>

}