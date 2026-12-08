package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol

data class DeeplinkModel(
    val link: String,
    val label: String? = null,
    val description: String? = null,
    val parameters: List<Parameter> = emptyList(),
) {
    data class Parameter(
        val paramName: String,
        val autoComplete: List<String> = emptyList(),
    )
}

class DeeplinkBuilder(private val link: String) {
    var label: String? = null
    var description: String? = null
    private val parameters = mutableListOf<DeeplinkModel.Parameter>()

    fun param(name: String, autoComplete: List<String> = emptyList()) {
        parameters.add(DeeplinkModel.Parameter(paramName = name, autoComplete = autoComplete))
    }
}

class SnapbugDeeplinksConfig : SnapbugPluginConfig {
    fun deeplink(
        link: String,
        label: String? = null,
        description: String? = null,
        block: DeeplinkBuilder.() -> Unit = {},
    ) {
        // no-op
    }
}

interface SnapbugDeeplinksPlugin : SnapbugPlugin {
    suspend fun registerDeeplinks(deeplinks: List<DeeplinkModel>)
}

object SnapbugDeeplinks : SnapbugPluginFactory<SnapbugDeeplinksConfig, SnapbugDeeplinksPlugin> {
    override val name: String = "Deeplinks"
    override val pluginId: String = Protocol.FromDevice.Deeplink.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugDeeplinksConfig()
    override fun install(
        pluginConfig: SnapbugDeeplinksConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDeeplinksPlugin {
        return SnapbugDeeplinksNoOpImpl()
    }
}

internal class SnapbugDeeplinksNoOpImpl : SnapbugPlugin, SnapbugDeeplinksPlugin {
    override val key: String = Protocol.FromDevice.Deeplink.Plugin

    override suspend fun onMessageReceived(method: String, body: String) {
        // no-op
    }

    override suspend fun onConnectedToServer() {
        // no-op
    }

    override suspend fun registerDeeplinks(deeplinks: List<DeeplinkModel>) {
        // no-op
    }
}

fun snapbugRegisterDeeplink(vararg deeplinks: String) {
    // no-op
}

fun snapbugRegisterDeeplinks(deeplinks: List<DeeplinkModel>) {
    // no-op
}
