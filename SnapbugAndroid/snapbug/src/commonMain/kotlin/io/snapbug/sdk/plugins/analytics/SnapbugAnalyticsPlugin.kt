package io.snapbug.sdk.plugins.analytics

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.analytics.mapper.analyticsItemsListToJson
import io.snapbug.sdk.plugins.analytics.mapper.analyticsItemsToJson
import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SnapbugAnalyticsConfig : SnapbugPluginConfig

interface SnapbugAnalyticsPlugin : SnapbugPlugin {
    fun registerAnalytics(analyticsItems: List<AnalyticsItem>)

    /** JSON array of the most recent retained analytics events (bounded ring buffer); `"[]"` when empty. */
    fun snapshot(): String
}

object SnapbugAnalytics : SnapbugPluginFactory<SnapbugAnalyticsConfig, SnapbugAnalyticsPlugin> {
    override val name: String = "Analytics"
    override val pluginId: String = Protocol.ToDevice.Analytics.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugAnalyticsConfig()
    override fun install(
        pluginConfig: SnapbugAnalyticsConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugAnalyticsPlugin {
        return SnapbugAnalyticsPluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender
        )
    }
}

internal class SnapbugAnalyticsPluginImpl(
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugAnalyticsPlugin {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ringBuffer = AnalyticsRingBuffer()

    override val key: String
        get() = Protocol.ToDevice.Analytics.Plugin

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        // no op
    }

    override fun registerAnalytics(analyticsItems: List<AnalyticsItem>) {
        analyticsItems.forEach(ringBuffer::add)
        sendAnalytics(analyticsItems)
    }

    override fun snapshot(): String = analyticsItemsListToJson(ringBuffer.snapshot())

    private fun sendAnalytics(analyticsItems: List<AnalyticsItem>) {
        analyticsItems.takeIf { it.isNotEmpty() }?.forEach { toSend ->
            scope.launch {
                try {
                    sender.send(
                        plugin = Protocol.FromDevice.Analytics.Plugin,
                        method = Protocol.FromDevice.Analytics.Method.AddItems,
                        body = analyticsItemsToJson(toSend),
                    )
                } catch (t: Throwable) {
                    SnapbugLogger.logError("error on sendAnalytics", t)
                }
            }
        }
    }
}
