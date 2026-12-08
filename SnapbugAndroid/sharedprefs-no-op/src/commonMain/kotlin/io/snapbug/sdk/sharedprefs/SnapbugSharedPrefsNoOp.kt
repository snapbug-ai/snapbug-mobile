package io.snapbug.sdk.sharedprefs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.sharedprefs.model.SnapbugSharedPreferenceModel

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
        snapbugConfig: SnapbugConfig
    ): SnapbugPreferencesPlugin {
        return SnapbugSharedPrefsNoOpImpl()
    }
}

internal class SnapbugSharedPrefsNoOpImpl : SnapbugPlugin, SnapbugPreferencesPlugin {
    override val key: String
        get() = Protocol.ToDevice.SharedPreferences.Plugin

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        // no op
    }

    override fun register(sharedPreference: SnapbugSharedPreferenceModel) {
        // no op
    }
}
