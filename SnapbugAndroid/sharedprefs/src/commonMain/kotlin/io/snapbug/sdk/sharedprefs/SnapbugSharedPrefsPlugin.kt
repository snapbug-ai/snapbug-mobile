package io.snapbug.sdk.sharedprefs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.sharedprefs.model.SnapbugSharedPreferenceModel
import io.snapbug.sdk.plugins.sharedprefs.SnapbugPreferences as CoreSnapbugPreferences
import io.snapbug.sdk.plugins.sharedprefs.SnapbugPreferencesPlugin as CoreSnapbugPreferencesPlugin

class SnapbugPreferencesConfig : SnapbugPluginConfig

/**
 * Snapbug Preferences Plugin.
 * Used to inspect SharedPreferences or other key-value stores.
 */
object SnapbugPreferences : SnapbugPluginFactory<SnapbugPreferencesConfig, SnapbugPreferencesPlugin> {
    override val name: String = "Preferences"
    override val pluginId: String = Protocol.ToDevice.SharedPreferences.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugPreferencesConfig()

    override fun install(
        pluginConfig: SnapbugPreferencesConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugPreferencesPlugin {
        val corePlugin = CoreSnapbugPreferences.install(
            pluginConfig = io.snapbug.sdk.plugins.sharedprefs.SnapbugPreferencesConfig(),
            snapbugConfig = snapbugConfig
        )
        return SnapbugPreferencesPluginWrapper(corePlugin)
    }
}

interface SnapbugPreferencesPlugin : SnapbugPlugin {
    fun register(sharedPreference: SnapbugSharedPreferenceModel)
}

private class SnapbugPreferencesPluginWrapper(
    private val delegate: CoreSnapbugPreferencesPlugin,
) : SnapbugPreferencesPlugin {
    override val key: String get() = delegate.key

    override fun register(sharedPreference: SnapbugSharedPreferenceModel) {
        delegate.register(
            io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel(
                fileName = sharedPreference.fileName,
            ),
        )
    }

    override suspend fun onMessageReceived(method: String, body: String) = delegate.onMessageReceived(method, body)
    override suspend fun onConnectedToServer() = delegate.onConnectedToServer()
}
