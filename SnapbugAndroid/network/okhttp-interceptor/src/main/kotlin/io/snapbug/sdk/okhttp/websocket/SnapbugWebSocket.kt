package io.snapbug.sdk.okhttp.websocket

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import io.snapbug.sdk.network.core.networkPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.lang.ref.WeakReference

object SnapbugWebSocket {

    // OkHttp calls listeners on its own reader thread; the plugin API is suspend,
    // so events are handed off here instead of blocking that thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Null when the network plugin is not installed (or the no-op artifact is used):
    // the wrappers then stay transparent and log nothing.
    private fun plugin(): SnapbugNetworkPlugin? = runCatching { Snapbug.networkPlugin }.getOrNull()

    private fun log(
        webSocket: WebSocket,
        event: SnapbugWebSocketEvent.Event,
        message: String? = null,
        size: Long = message?.toByteArray()?.size?.toLong() ?: 0L,
        error: Throwable? = null,
    ) {
        val plugin = plugin() ?: return
        val webSocketEvent = SnapbugWebSocketEvent(
            websocketUrl = webSocket.request().url.toString(),
            event = event,
            size = size,
            message = message,
            error = error,
        )
        scope.launch { plugin.logWebSocket(webSocketEvent) }
    }

    private fun ByteString.describe(): String =
        runCatching { utf8() }.getOrNull()
            ?.takeIf { text -> text.none { it == '�' } }
            ?: "[binary ${size} bytes] ${hex()}"

    fun send(webSocket: WebSocket, text: String): Boolean {
        log(
            webSocket = webSocket,
            event = SnapbugWebSocketEvent.Event.SendMessage,
            message = text,
        )
        return webSocket.send(text = text)
    }

    fun send(webSocket: WebSocket, bytes: ByteString): Boolean {
        log(
            webSocket = webSocket,
            event = SnapbugWebSocketEvent.Event.SendMessage,
            message = bytes.describe(),
            size = bytes.size.toLong(),
        )
        return webSocket.send(bytes = bytes)
    }

    data class Listener(val listener: WebSocketListener, val id: String) : WebSocketListener() {

        private var websocketRef: WeakReference<WebSocket>? = null

        init {
            // Lets the inspector push a fake incoming message to this socket: it reaches the
            // app's listener exactly as if the server had sent it (and is logged as received).
            val plugin = plugin()
            if (plugin != null) {
                val mockListener = object : SnapbugWebSocketMockListener {
                    override fun onMessage(message: String) {
                        websocketRef?.get()?.let { websocket -> onMessage(websocket, message) }
                    }
                }
                scope.launch { plugin.registerWebSocketMockListener(id = id, listener = mockListener) }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.Closed,
            )
            listener.onClosed(webSocket, code, reason)
            super.onClosed(webSocket, code, reason)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.Closing,
            )
            listener.onClosing(webSocket, code, reason)
            super.onClosing(webSocket, code, reason)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?
        ) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.Error,
                error = t,
            )
            listener.onFailure(webSocket, t, response)
            super.onFailure(webSocket, t, response)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.ReceiveMessage,
                message = text,
            )
            listener.onMessage(webSocket, text)
            super.onMessage(webSocket, text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.ReceiveMessage,
                message = bytes.describe(),
                size = bytes.size.toLong(),
            )
            listener.onMessage(webSocket, bytes)
            super.onMessage(webSocket, bytes)
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            log(
                webSocket = webSocket,
                event = SnapbugWebSocketEvent.Event.Open,
            )
            websocketRef = WeakReference(webSocket)
            listener.onOpen(webSocket, response)
            super.onOpen(webSocket, response)
        }

    }
}

fun WebSocket.sendWithSnapbug(text: String) = SnapbugWebSocket.send(this, text)
fun WebSocket.sendWithSnapbug(bytes: ByteString) = SnapbugWebSocket.send(this, bytes)

fun WebSocketListener.listenWithSnapbug(id: String): WebSocketListener {
    return SnapbugWebSocket.Listener(this, id = id)
}
