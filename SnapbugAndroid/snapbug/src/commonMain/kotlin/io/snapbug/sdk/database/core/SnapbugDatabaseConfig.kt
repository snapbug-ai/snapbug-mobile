package io.snapbug.sdk.database.core

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.dsl.SnapbugMarker

class SnapbugDatabaseConfig(
    val context: SnapbugContext
) : SnapbugPluginConfig {

    @SnapbugMarker
    val providers: MutableList<SnapbugDatabaseProvider> = mutableListOf()

}
