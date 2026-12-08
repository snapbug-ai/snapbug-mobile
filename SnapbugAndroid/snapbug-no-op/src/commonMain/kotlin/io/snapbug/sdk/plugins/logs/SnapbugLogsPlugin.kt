package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugLogsConfig : SnapbugPluginConfig

interface SnapbugLogsPlugin : SnapbugPlugin {
    fun recentLines(): List<String>
}

object SnapbugLogs : SnapbugPluginFactory<SnapbugLogsConfig, SnapbugPlugin> {
    override val name: String = "Logs"
    override val pluginId: String = "logs"

    override fun createConfig(context: SnapbugContext) = SnapbugLogsConfig()

    override fun install(
        pluginConfig: SnapbugLogsConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPlugin = SnapbugLogsNoOpImpl()
}

internal class SnapbugLogsNoOpImpl : SnapbugPlugin, SnapbugLogsPlugin {
    override val key: String = "logs"
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
    override fun recentLines(): List<String> = emptyList()
}
