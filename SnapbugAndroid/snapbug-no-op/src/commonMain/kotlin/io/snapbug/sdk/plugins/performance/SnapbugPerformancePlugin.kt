package io.snapbug.sdk.plugins.performance

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugPerformanceConfig : SnapbugPluginConfig

object SnapbugPerformance : SnapbugPluginFactory<SnapbugPerformanceConfig, SnapbugPlugin> {
    override val name: String = "Performance"
    override val pluginId: String = "performance"
    override fun createConfig(context: SnapbugContext) = SnapbugPerformanceConfig()
    override fun install(
        pluginConfig: SnapbugPerformanceConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPlugin = SnapbugPerformanceNoOpImpl()
}

internal class SnapbugPerformanceNoOpImpl : SnapbugPlugin {
    override val key: String = "performance"
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
}
