package io.snapbug.sdk

import io.snapbug.sdk.dsl.SnapbugMarker

/**
 * Base interface for all Snapbug plugins.
 * Plugins can receive messages from the server and react to connection events.
 */
interface SnapbugPlugin {
    val key: String

    suspend fun onMessageReceived(
        method: String,
        body: String,
    )

    suspend fun onConnectedToServer()
}

interface SnapbugPluginConfig

/**
 * A unique key for identifying a Snapbug plugin.
 */
interface SnapbugPluginKey<Config : Any, PluginInstance : Any> {
    val name: String
    val pluginId: String
}

/**
 * A factory for creating and installing Snapbug plugins.
 * This is the entry point for Ktor-style [install] calls.
 */
interface SnapbugPluginFactory<Config : SnapbugPluginConfig, PluginInstance : SnapbugPlugin> :
    SnapbugPluginKey<Config, PluginInstance> {

    @SnapbugMarker
    fun createEncoding(): SnapbugEncoding = DefaultEncoding()

    /**
     * Create a default configuration instance for the plugin.
     */
    fun createConfig(context: SnapbugContext): Config

    /**
     * Install the plugin into the [io.snapbug.sdk.SnapbugApp] instance with the given [pluginConfig].
     */
    @OptIn(SnapbugMarker::class)
    fun install(pluginConfig: Config, snapbugConfig: SnapbugConfig): PluginInstance

}
