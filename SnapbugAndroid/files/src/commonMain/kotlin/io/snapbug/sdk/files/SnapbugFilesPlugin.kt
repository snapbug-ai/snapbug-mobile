package io.snapbug.sdk.files

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.files.SnapbugFiles as CoreSnapbugFiles
import io.snapbug.sdk.plugins.files.SnapbugFilesPlugin as CoreSnapbugFilesPlugin

class SnapbugFilesConfig : SnapbugPluginConfig {
    val roots = mutableListOf<String>()
}

/**
 * Snapbug Files Plugin.
 * Used to inspect and download files from the device.
 */
object SnapbugFiles : SnapbugPluginFactory<SnapbugFilesConfig, SnapbugFilesPlugin> {
    override val name: String = "Files"
    override val pluginId: String = Protocol.ToDevice.Files.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugFilesConfig()

    override fun install(
        pluginConfig: SnapbugFilesConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugFilesPlugin {
        val corePlugin = CoreSnapbugFiles.install(
            pluginConfig = io.snapbug.sdk.plugins.files.SnapbugFilesConfig(),
            snapbugConfig = snapbugConfig
        )
        return SnapbugFilesPluginWrapper(corePlugin)
    }
}

interface SnapbugFilesPlugin : SnapbugPlugin

private class SnapbugFilesPluginWrapper(
    private val delegate: CoreSnapbugFilesPlugin,
) : SnapbugFilesPlugin {
    override val key: String get() = delegate.key
    override suspend fun onMessageReceived(method: String, body: String) = delegate.onMessageReceived(method, body)
    override suspend fun onConnectedToServer() = delegate.onConnectedToServer()
}
