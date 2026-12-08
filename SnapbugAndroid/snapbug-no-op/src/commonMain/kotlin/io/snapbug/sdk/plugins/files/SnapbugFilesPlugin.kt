package io.snapbug.sdk.plugins.files

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugFilesConfig : SnapbugPluginConfig {
    val roots = mutableListOf<String>()
}

interface SnapbugFilesPlugin : SnapbugPlugin

object SnapbugFiles : SnapbugPluginFactory<SnapbugFilesConfig, SnapbugFilesPlugin> {
    override val name: String = "Files"
    override val pluginId: String = Protocol.ToDevice.Files.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugFilesConfig()
    override fun install(
        pluginConfig: SnapbugFilesConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugFilesPlugin = SnapbugFilesNoOpImpl()
}

internal class SnapbugFilesNoOpImpl : SnapbugPlugin, SnapbugFilesPlugin {
    override val key: String = Protocol.ToDevice.Files.Plugin
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
}
