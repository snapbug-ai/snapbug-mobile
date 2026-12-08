package io.snapbug.sdk.database.core

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized

class SnapbugDatabaseConfig(
    val context: SnapbugContext,
) : SnapbugPluginConfig {
    @SnapbugMarker
    val providers: MutableList<SnapbugDatabaseProvider> = mutableListOf()
}

interface SnapbugDatabasePlugin : SnapbugPlugin {
    @SnapbugMarker
    val providers: List<SnapbugDatabaseProvider>

    fun register(snapbugDatabaseModel: SnapbugDatabaseModel)
    fun logQuery(dbName: String, sqlQuery: String, bindArgs: List<Any?>)
}

object SnapbugDatabase : SnapbugPluginFactory<SnapbugDatabaseConfig, SnapbugDatabasePlugin> {
    override val name: String = "Database"
    override val pluginId: String = Protocol.ToDevice.Database.Plugin
    override fun createConfig(context: SnapbugContext): SnapbugDatabaseConfig = SnapbugDatabaseConfig(context)
    override fun install(
        pluginConfig: SnapbugDatabaseConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugDatabasePlugin = SnapbugDatabasePluginNoOp
        .also { SnapbugDatabasePluginNoOp.plugin = it }
}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.databasePlugin: SnapbugDatabasePlugin
    get() = SnapbugDatabasePluginNoOp.plugin ?: pluginNotInitialized("Database")

private object SnapbugDatabasePluginNoOp : SnapbugDatabasePlugin {
    var plugin: SnapbugDatabasePlugin? = null

    override val key: String = Protocol.FromDevice.Database.Plugin
    @SnapbugMarker
    override val providers: List<SnapbugDatabaseProvider> = emptyList()

    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
    override fun register(snapbugDatabaseModel: SnapbugDatabaseModel) = Unit
    override fun logQuery(dbName: String, sqlQuery: String, bindArgs: List<Any?>) = Unit
}
