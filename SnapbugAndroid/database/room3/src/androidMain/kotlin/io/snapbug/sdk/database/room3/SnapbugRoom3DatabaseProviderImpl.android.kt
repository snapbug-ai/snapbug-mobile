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
        // Start the recursive search from the base databases directory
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
                // If it's a directory, recursively call this function
                scanDirectoryForDatabases(
                    directory = file,
                    depth = depth + 1,
                    foundDatabases = foundDatabases,
                )
            } else {
                // If it's a file, check if it's a database file
                if (file.isFile &&
                    !file.name.endsWith("-wal") && // Write-Ahead Log
                    !file.name.endsWith("-shm") && // Shared-Memory
                    !file.name.endsWith("-journal") // Older journaling mode
                ) {
                    foundDatabases.add(
                        SnapbugFileDatabaseModel(
                            id = file.absolutePath, // Use absolute path for unique ID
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