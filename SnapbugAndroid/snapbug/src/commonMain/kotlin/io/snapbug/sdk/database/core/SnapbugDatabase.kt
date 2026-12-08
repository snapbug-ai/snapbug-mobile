package io.snapbug.sdk.database.core

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugEncoding
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.dsl.SnapbugMarker

object SnapbugDatabase : SnapbugPluginFactory<SnapbugDatabaseConfig, SnapbugDatabasePlugin> {
    override val name: String = "Database"
    override val pluginId: String = Protocol.ToDevice.Database.Plugin

    @SnapbugMarker
    override fun createEncoding(): SnapbugEncoding = SnapbugDatabaseEncoding()

    override fun createConfig(context: SnapbugContext): SnapbugDatabaseConfig =
        SnapbugDatabaseConfig(context)

    @OptIn(SnapbugMarker::class)
    override fun install(
        pluginConfig: SnapbugDatabaseConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDatabasePlugin {
        return SnapbugDatabasePluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender,
            scope = snapbugConfig.scope,
            providers = pluginConfig.providers
        )
            .also { SnapbugDatabasePluginImpl.plugin = it }
    }

}
