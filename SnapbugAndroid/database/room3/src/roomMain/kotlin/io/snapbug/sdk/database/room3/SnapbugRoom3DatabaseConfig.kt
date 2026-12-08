package io.snapbug.sdk.database.room3

import io.snapbug.sdk.database.core.SnapbugDatabaseConfig
import io.snapbug.sdk.dsl.SnapbugMarker

class SnapbugRoom3DatabaseConfig internal constructor() {
    internal val paths: MutableList<String> = mutableListOf()

    fun path(path: String) {
        paths.add(path)
    }

}

@OptIn(SnapbugMarker::class)
fun SnapbugDatabaseConfig.room(block: SnapbugRoom3DatabaseConfig.() -> Unit = {}) {
    val config = SnapbugRoom3DatabaseConfig().apply(block)

    providers.add(
        SnapbugRoom3DatabaseProviderImpl(
            context = context,
            paths = config.paths
        )
    )
}