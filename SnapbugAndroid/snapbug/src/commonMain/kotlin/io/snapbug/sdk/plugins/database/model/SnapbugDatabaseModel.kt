package io.snapbug.sdk.plugins.database.model

interface SnapbugDatabaseModel {
    val displayName: String
}

data class SnapbugFileDatabaseModel(
    val absolutePath: String,
    override val displayName: String,
) : SnapbugDatabaseModel
