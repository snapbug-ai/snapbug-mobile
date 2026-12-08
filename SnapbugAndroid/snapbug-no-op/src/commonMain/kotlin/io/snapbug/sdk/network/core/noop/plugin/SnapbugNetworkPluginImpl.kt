package io.snapbug.sdk.network.core.noop.plugin

import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import io.snapbug.sdk.network.core.model.MockNetworkResponse

internal class SnapbugNetworkPluginImpl : SnapbugPlugin, SnapbugNetworkPlugin {
    override val key: String = "NETWORK"
    override val mocks: Collection<MockNetworkResponse> = emptyList()
    override val badQualityConfig: BadQualityConfig? = null
    override val captureImageBytes: Boolean = true
    override val maxImageBytesSize: Long = 512_000L

    override suspend fun onMessageReceived(method: String, body: String) = Unit // No op
    override suspend fun onConnectedToServer() = Unit // No op

    override fun logRequest(request: SnapbugNetworkCallRequest) = Unit // No op
    override fun logResponse(response: SnapbugNetworkCallResponse) = Unit // No op
    override fun snapshot(): String = "[]"

    override suspend fun logWebSocket(event: SnapbugWebSocketEvent) = Unit // No op
    override suspend fun registerWebSocketMockListener(
        id: String,
        listener: SnapbugWebSocketMockListener
    ) = Unit // No op

    companion object {
        var plugin: SnapbugNetworkPlugin? = null
    }
}