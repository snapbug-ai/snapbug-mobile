package io.snapbug.sdk.database.room

import io.snapbug.sdk.database.core.SnapbugDatabaseConfig
import io.snapbug.sdk.dsl.SnapbugMarker

class SnapbugRoomDatabaseConfig internal constructor() {
    internal val paths: MutableList<String> = mutableListOf()

    fun path(path: String) {
        paths.add(path)
    }

}

@OptIn(SnapbugMarker::class)
fun SnapbugDatabaseConfig.room(block: SnapbugRoomDatabaseConfig.() -> Unit = {}) {
    val config = SnapbugRoomDatabaseConfig().apply(block)

    providers.add(
        SnapbugRoomDatabaseProviderImpl(
            context = context,
            paths = config.paths
        )
    )
}