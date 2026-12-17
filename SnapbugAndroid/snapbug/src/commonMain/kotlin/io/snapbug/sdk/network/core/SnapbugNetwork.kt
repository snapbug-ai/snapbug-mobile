package io.snapbug.sdk.network.core

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.plugin.SnapbugNetworkPluginImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob

class SnapbugNetworkConfig : SnapbugPluginConfig {
    var badQualityConfig: BadQualityConfig? = null
    val mocks = mutableListOf<MockNetworkResponse>()
    var captureImageBytes: Boolean = true
    var maxImageBytesSize: Long = 512_000L

    /**
     * Headers whose values are masked before they leave the device. Matched case-insensitively.
     * Add your own (`redactHeaders += "X-Client-Secret"`) or call `clear()` to send everything.
     */
    val redactHeaders: MutableSet<String> = DEFAULT_REDACTED_HEADERS.toMutableSet()

    /**
     * JSON fields, form fields and URL query parameters whose values are masked before they leave the
     * device. Matched ignoring case, `_` and `-`. Applies to every network source, including the iOS,
     * Flutter and React Native layers.
     */
    val redactFields: MutableSet<String> = DEFAULT_REDACTED_FIELDS.toMutableSet()
}

interface SnapbugNetworkPlugin : SnapbugPlugin {
    val mocks: Collection<MockNetworkResponse>
    val badQualityConfig: BadQualityConfig?
    val captureImageBytes: Boolean
    val maxImageBytesSize: Long

    fun logRequest(request: SnapbugNetworkCallRequest)
    fun logResponse(response: SnapbugNetworkCallResponse)

    /** JSON array snapshot of recently buffered request/response bodies (see [NetworkRingBuffer]); `"[]"` when empty. */
    fun snapshot(): String

    suspend fun logWebSocket(
        event: SnapbugWebSocketEvent,
    )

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
        return SnapbugNetworkPluginImpl(
            context = snapbugConfig.context,
            sender = snapbugConfig.client as SnapbugMessageSender,
            coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            captureImageBytes = pluginConfig.captureImageBytes,
            maxImageBytesSize = pluginConfig.maxImageBytesSize,
            redactor = NetworkRedactor(pluginConfig.redactHeaders, pluginConfig.redactFields),
        )
            .also { SnapbugNetworkPluginImpl.plugin = it }
    }

}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.networkPlugin: SnapbugNetworkPlugin
    get() = SnapbugNetworkPluginImpl.plugin ?: pluginNotInitialized("Network")