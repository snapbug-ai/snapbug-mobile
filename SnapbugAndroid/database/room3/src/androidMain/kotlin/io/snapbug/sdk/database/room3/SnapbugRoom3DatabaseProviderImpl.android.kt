package io.snapbug.sdk.database.room3

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.database.core.databasePlugin
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.database.core.model.SnapbugFileDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker
import java.io.File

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
        val databasesDir = context.context.getDatabasePath("dummy_db")
            .parentFile
            ?: return emptyList()

        val foundDatabases = mutableListOf<SnapbugDatabaseModel>()
        scanDirectoryForDatabases(
            directory = databasesDir,
            depth = 0,
            foundDatabases = foundDatabases
        )

        return foundDatabases
    }

    private fun scanDirectoryForDatabases(
        directory: File,
        depth: Int,
        foundDatabases: MutableList<SnapbugDatabaseModel>
    ) {
        if (depth >= MAX_DEPTH) {
            return
        }
        directory.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                scanDirectoryForDatabases(
                    directory = file,
                    depth = depth + 1,
                    foundDatabases = foundDatabases,
                )
            } else {
                if (file.isFile &&
                    !file.name.endsWith("-wal") && // SQLite sidecar files, not databases
                    !file.name.endsWith("-shm") &&
                    !file.name.endsWith("-journal")
                ) {
                    foundDatabases.add(
                        SnapbugFileDatabaseModel(
                            id = file.absolutePath,
                            displayName = file.name,
                            absolutePath = file.absolutePath
                        )
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_DEPTH = 7
    }
}