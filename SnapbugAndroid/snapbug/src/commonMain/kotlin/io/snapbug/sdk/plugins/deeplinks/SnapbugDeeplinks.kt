package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkModel

object SnapbugDeeplinks : SnapbugPluginFactory<SnapbugDeeplinksConfig, SnapbugDeeplinksPlugin> {
    override val name: String = "Deeplinks"
    override val pluginId: String = SnapbugDeeplinks::class.simpleName!!
    override fun createConfig(context: SnapbugContext) = SnapbugDeeplinksConfigImpl()

    @OptIn(SnapbugMarker::class)
    override fun install(
        pluginConfig: SnapbugDeeplinksConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDeeplinksPlugin {
        return SnapbugDeeplinksPluginImpl(
            deeplinks = pluginConfig.deeplinks(),
            sender = snapbugConfig.client as SnapbugMessageSender,
        )
    }
}

internal class SnapbugDeeplinksPluginImpl(
    private val deeplinks: List<DeeplinkModel>,
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugDeeplinksPlugin {
    override val key: String = "DEEP_LINK"

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        registerDeeplinks(deeplinks)
    }

    override suspend fun registerDeeplinks(deeplinks: List<DeeplinkModel>) {
        try {
            sender.send(
                plugin = Protocol.FromDevice.Deeplink.Plugin,
                method = Protocol.FromDevice.Deeplink.Method.GetDeeplinks,
                body = toDeeplinksJson(deeplinks)
            )
        } catch (t: Throwable) {
            t.printStackTrace()
            SnapbugLogger.logError("deeplink mapping error", t)
        }
    }
}
