package io.snapbug.sdk.websocket

import kotlin.Throws
import io.snapbug.sdk.SnapbugLogger
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual fun buildSnapbugWebSocketClient(): SnapbugWebSocketClient {
    return SnapbugWebSocketClientImpl()
}

internal class SnapbugWebSocketClientImpl : SnapbugWebSocketClient {

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null

    private val queue = MessageQueue(capacity = 200)

    @Throws(Throwable::class)
    override suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        connectUrl(
            url = "ws://$address:$port",
            onMessageReceived = onMessageReceived,
            onClosed = onClosed,
        )
    }

    override suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        // if already connected, do nothing
        if (webSocket != null) return

        return suspendCancellableCoroutine { continuation ->
            val connectionListener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    SnapbugLogger.log("✅ WebSocket Connection Opened!")

                    this@SnapbugWebSocketClientImpl.webSocket = webSocket
                    if (continuation.isActive) {
                        continuation.resume(Unit)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    SnapbugLogger.log("WEBSOCKET <----- Receiving $text")

                    onMessageReceived(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    SnapbugLogger.log("WebSocket closing: $code $reason")
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    SnapbugLogger.log("WebSocket closed: $code $reason")
                    this@SnapbugWebSocketClientImpl.webSocket = null
                    onClosed()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    SnapbugLogger.logError("❌ WebSocket Connection Failed: ${t.message}", t)
                    this@SnapbugWebSocketClientImpl.webSocket = null
                    onClosed()
                    // Connection failed, resume the coroutine with an exception
                    if (continuation.isActive) {
                        continuation.resumeWithException(t)
                    }
                }
            }

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Snapbug")
                .build()

            val newWebSocket = client.newWebSocket(request, connectionListener)

            // if the coroutine is canceled
            // ensure we close the websocket.
            continuation.invokeOnCancellation {
                SnapbugLogger.log("Coroutine cancelled. Closing WebSocket.")
                newWebSocket.cancel()
            }
        }
    }

    override suspend fun sendMessage(message: String): Boolean {
        webSocket ?: run { queue.add(message) }
        SnapbugLogger.log("WEBSOCKET ----> send $message")
        return webSocket?.send(message) ?: false
    }

    override suspend fun sendMessageImmediate(message: String): Boolean {
        val ws = webSocket ?: return false
        SnapbugLogger.log("WEBSOCKET ----> send immediate $message")
        return ws.send(message)
    }

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean {
        val ws = webSocket ?: return false
        SnapbugLogger.log("WEBSOCKET ----> send binary (${data.size} bytes)")
        return ws.send(okio.ByteString.of(*data))
    }

    // Очередь OkHttp: байты, принятые send(), но ещё не записанные в сеть.
    override fun queuedBytes(): Long = webSocket?.queueSize() ?: 0L

    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean {
        // false и при переполнении: OkHttp отказывает, когда очередь превысила бы 16 МиБ.
        return webSocket?.send(bytes.toByteString()) ?: false
    }

    override suspend fun sendPendingMessages() {
        var message = queue.poll()
        while (message != null) {
            sendMessage(message)
            message = queue.poll()
        }
    }

    override suspend fun disconnect() {
        webSocket?.close(1000, "Client disconnecting")
        webSocket = null
    }
}