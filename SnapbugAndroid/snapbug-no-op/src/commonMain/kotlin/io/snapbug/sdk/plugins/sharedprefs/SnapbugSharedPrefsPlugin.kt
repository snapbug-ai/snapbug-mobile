package io.snapbug.sdk.plugins.sharedprefs

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel

class SnapbugPreferencesConfig : SnapbugPluginConfig

interface SnapbugPreferencesPlugin : SnapbugPlugin {
    fun register(sharedPreference: SnapbugSharedPreferenceModel)
}

object SnapbugPreferences : SnapbugPluginFactory<SnapbugPreferencesConfig, SnapbugPreferencesPlugin> {
    override val name: String = "Preferences"
    override val pluginId: String = Protocol.ToDevice.SharedPreferences.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugPreferencesConfig()
    override fun install(
        pluginConfig: SnapbugPreferencesConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPreferencesPlugin = SnapbugPreferencesNoOpImpl()
}

internal class SnapbugPreferencesNoOpImpl : SnapbugPlugin, SnapbugPreferencesPlugin {
    override val key: String = Protocol.ToDevice.SharedPreferences.Plugin
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
    override fun register(sharedPreference: SnapbugSharedPreferenceModel) = Unit
}
