package io.snapbug.sdk.network.core.plugin

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.network.core.datasource.buildSnapbugNetworkDataSource
import io.snapbug.sdk.network.core.mapper.snapbugNetworkCallRequestToJson
import io.snapbug.sdk.network.core.mapper.snapbugNetworkCallResponseToJson
import io.snapbug.sdk.network.core.mapper.snapbugNetworkWebSocketEventToJson
import io.snapbug.sdk.network.core.mapper.parseBadQualityConfig
import io.snapbug.sdk.network.core.mapper.parseMockResponses
import io.snapbug.sdk.network.core.mapper.parseWebSocketMockMessage
import io.snapbug.sdk.network.core.mapper.webSocketIdsToJsonArray
import io.snapbug.sdk.network.core.NetworkRedactor
import io.snapbug.sdk.network.core.NetworkRingBuffer
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val SNAPBUG_NETWORK_MOCKS_JSON = "snapbug_network_mocks.json"
internal const val SNAPBUG_NETWORK_BAD_CONFIG_JSON = "snapbug_network_bad_config.json"

internal class SnapbugNetworkPluginImpl(
    context: SnapbugContext,
    private var sender: SnapbugMessageSender,
    private val coroutineScope: CoroutineScope,
    override val captureImageBytes: Boolean = true,
    override val maxImageBytesSize: Long = 512_000L,
    val redactor: NetworkRedactor = NetworkRedactor(),
) : SnapbugPlugin, SnapbugNetworkPlugin {
    override val key: String = "NETWORK"

    private val dataSource = buildSnapbugNetworkDataSource(context)

    private val websocketListeners =
        MutableStateFlow<Map<String, SnapbugWebSocketMockListener>>(emptyMap())

    private val _mocks = MutableStateFlow(dataSource.loadMocksFromFile())
    override val mocks: List<MockNetworkResponse>
        get() = _mocks.value

    private val _badQualityConfig = MutableStateFlow(dataSource.loadBadNetworkConfig())

    override val badQualityConfig: BadQualityConfig?
        get() = _badQualityConfig.value

    /** Bounded buffer of recent request/response bodies for [snapshot] (see [NetworkRingBuffer]). */
    private val ringBuffer = NetworkRingBuffer()

    override fun logRequest(request: SnapbugNetworkCallRequest) {
        try {
            val json = redactor.redactMessage(request.snapbugNetworkCallRequestToJson())
            ringBuffer.addRaw(json, json.encodeToByteArray().size)
            coroutineScope.launch {
                sender.send(
                    plugin = Protocol.FromDevice.Network.Plugin,
                    method = Protocol.FromDevice.Network.Method.LogNetworkCallRequest,
                    body = json,
                )
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("Network json mapping error", t)
        }
    }

    override fun logResponse(response: SnapbugNetworkCallResponse) {
        val json = try {
            redactor.redactMessage(response.snapbugNetworkCallResponseToJson()).also {
                ringBuffer.addRaw(it, it.encodeToByteArray().size)
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("Network json mapping error", t)
            null
        }
        coroutineScope.launch {
            delay(200) // to be sure the request is handled before the response
            val body = json ?: return@launch
            try {
                sender.send(
                    plugin = Protocol.FromDevice.Network.Plugin,
                    method = Protocol.FromDevice.Network.Method.LogNetworkCallResponse,
                    body = body,
                )
            } catch (t: Throwable) {
                SnapbugLogger.logError("Network json mapping error", t)
            }
        }
    }

    override fun snapshot(): String =
        "[" + ringBuffer.snapshotRaw().joinToString(",") + "]"

    override suspend fun logWebSocket(
        event: SnapbugWebSocketEvent,
    ) {
        coroutineScope.launch {
            try {
                sender.send(
                    plugin = Protocol.FromDevice.Network.Plugin,
                    method = Protocol.FromDevice.Network.Method.LogWebSocketEvent,
                    body = redactor.redactMessage(event.snapbugNetworkWebSocketEventToJson()),
                )
            } catch (t: Throwable) {
                SnapbugLogger.logError("Network json mapping error", t)
            }
        }
    }

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        when (method) {
            Protocol.ToDevice.Network.Method.SetupMocks -> {
                val setup = parseMockResponses(jsonString = body)
                _mocks.update { setup }
                dataSource.saveMocksToFile(mocks)
            }

            Protocol.ToDevice.Network.Method.SetupBadNetworkConfig -> {
                val config = parseBadQualityConfig(jsonString = body)
                _badQualityConfig.update { config }
                dataSource.saveBadNetworkConfig(config)
            }

            Protocol.ToDevice.Network.Method.WebsocketMockMessage -> {
                val message = parseWebSocketMockMessage(jsonString = body)
                if (message != null) {
                    websocketListeners.value[message.id]?.onMessage(message.message)
                }
            }
        }
    }

    override suspend fun onConnectedToServer() {
        updateWebSocketIds()
    }

    override suspend fun registerWebSocketMockListener(
        id: String,
        listener: SnapbugWebSocketMockListener
    ) {
        websocketListeners.update {
            it + (id to listener)
        }
        updateWebSocketIds()
    }

    private suspend fun updateWebSocketIds() {
        sender.send(
            plugin = Protocol.FromDevice.Network.Plugin,
            method = Protocol.FromDevice.Network.Method.RegisterWebSocketIds,
            body = webSocketIdsToJsonArray(ids = websocketListeners.value.keys),
        )
    }

    companion object {
        var plugin: SnapbugNetworkPlugin? = null

        /**
         * Masks a network message that arrived through the bridge (iOS URLSession, Flutter, React
         * Native) with the same rules as the native integrations; default rules if the network plugin
         * is not installed.
         */
        internal fun redactBridgeMessage(body: String): String =
            ((plugin as? SnapbugNetworkPluginImpl)?.redactor ?: defaultRedactor).redactMessage(body)

        private val defaultRedactor by lazy { NetworkRedactor() }
    }
}