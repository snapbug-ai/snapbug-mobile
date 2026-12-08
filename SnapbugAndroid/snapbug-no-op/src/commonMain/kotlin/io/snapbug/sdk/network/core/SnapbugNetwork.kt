package io.snapbug.sdk.network.core

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized
import io.snapbug.sdk.network.core.noop.plugin.SnapbugNetworkPluginImpl
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener

class SnapbugNetworkConfig : SnapbugPluginConfig {
    var badQualityConfig: BadQualityConfig? = null
    val mocks = mutableListOf<MockNetworkResponse>()
    var captureImageBytes: Boolean = true
    var maxImageBytesSize: Long = 512_000L
}

interface SnapbugNetworkPlugin : SnapbugPlugin {
    val mocks: Collection<MockNetworkResponse>
    val badQualityConfig: BadQualityConfig?
    val captureImageBytes: Boolean
    val maxImageBytesSize: Long

    fun logRequest(request: SnapbugNetworkCallRequest)
    fun logResponse(response: SnapbugNetworkCallResponse)

    /** No-op mirror of [io.snapbug.sdk.network.core.SnapbugNetworkPlugin.snapshot]; always `"[]"`. */
    fun snapshot(): String

    suspend fun logWebSocket(event: SnapbugWebSocketEvent)
    suspend fun registerWebSocketMockListener(id: String, listener: SnapbugWebSocketMockListener)
}

object SnapbugNetwork : SnapbugPluginFactory<SnapbugNetworkConfig, SnapbugNetworkPlugin> {
    override val name: String = "Network"
    override val pluginId: String = Protocol.ToDevice.Network.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugNetworkConfig()

    @OptIn(SnapbugMarker::class)
    override fun install(
        pluginConfig: SnapbugNetworkConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugNetworkPlugin {
        return SnapbugNetworkPluginImpl()
            .also { SnapbugNetworkPluginImpl.plugin = it }
    }

}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.networkPlugin: SnapbugNetworkPlugin
    get() = SnapbugNetworkPluginImpl.plugin ?: pluginNotInitialized("Network")
