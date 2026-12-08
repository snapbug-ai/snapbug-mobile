package io.snapbug.sdk.websocket


import io.snapbug.sdk.SnapbugLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readReason
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal actual fun buildSnapbugWebSocketClient(): SnapbugWebSocketClient {
    return SnapbugWebSocketClientIOs()
}

internal class SnapbugWebSocketClientIOs() : SnapbugWebSocketClient {

    private val client = HttpClient(Darwin.create()) {
        install(WebSockets)
        defaultRequest {
            header(HttpHeaders.UserAgent, "Snapbug")
        }
    }

    private var session: DefaultClientWebSocketSession? = null
    private val queue = MessageQueue(capacity = 200)

    override suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        connectUrl(
            url = "ws://$address:$port/",
            onMessageReceived = onMessageReceived,
            onClosed = onClosed,
        )
    }

    override suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        if (session != null) return

        try {
            SnapbugLogger.log("🔌 Trying to connect $url ...")

            val wsSession = client.webSocketSession(url)

            session = wsSession
            SnapbugLogger.log("✅ WebSocket connected at $url")

            // Lancer un job pour écouter les messages entrants
            CoroutineScope(Dispatchers.Default).launch {
                try {
                    for (frame in wsSession.incoming) {
                        when (frame) {
                            is Frame.Text -> {
                                val text = frame.readText()
                                SnapbugLogger.log("WEBSOCKET <----- received : $text")
                                onMessageReceived(text)
                            }
                            is Frame.Close -> {
                                SnapbugLogger.log("🔒 WebSocket closed (${frame.readReason()})")
                                disconnect()
                                onClosed()
                                break
                            }
                            else -> Unit
                        }
                    }
                    SnapbugLogger.log("❌ WebSocket closed without reason")
                } catch (e: Exception) {
                    SnapbugLogger.logError("❌ WebSocket error : ${e.message}", e)
                } finally {
                    disconnect()
                    onClosed()
                }
            }

        } catch (t: Throwable) {
            SnapbugLogger.logError("❌ WebSocket connection failed : ${t.message}", t)
            throw t
        }
    }

    override suspend fun sendMessage(message: String): Boolean {
        val currentSession = session
        if (currentSession == null) {
            queue.add(message)
            SnapbugLogger.log("🕒 WebSocket not connected, message saved in the queue : $message")
            return false
        }

        return try {
            currentSession.send(Frame.Text(message))
            SnapbugLogger.log("WEBSOCKET ----> Sent : $message")
            true
        } catch (e: Exception) {
            SnapbugLogger.logError("❌ Failed to send : ${e.message}", e)
            false
        }
    }

    override suspend fun sendMessageImmediate(message: String): Boolean {
        val currentSession = session ?: return false
        return try {
            currentSession.send(Frame.Text(message))
            SnapbugLogger.log("WEBSOCKET ----> Sent immediate : $message")
            true
        } catch (e: Exception) {
            SnapbugLogger.logError("❌ Failed to send immediate : ${e.message}", e)
            false
        }
    }

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean {
        val currentSession = session ?: return false
        return try {
            currentSession.send(Frame.Binary(true, data))
            SnapbugLogger.log("WEBSOCKET ----> Sent binary (${data.size} bytes)")
            true
        } catch (e: Exception) {
            SnapbugLogger.logError("❌ Failed to send binary: ${e.message}", e)
            false
        }
    }

    // Ktor не отдаёт размер исходящей очереди: send() сам подвешивает корутину,
    // пока канал сессии занят, — давление возникает естественно.
    override fun queuedBytes(): Long = 0L

    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean {
        val currentSession = session ?: return false
        return try {
            currentSession.send(Frame.Binary(true, bytes))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SnapbugLogger.logError("❌ Failed to send binary frame: ${e.message}", e)
            false
        }
    }

    override suspend fun sendPendingMessages() {
        var message = queue.poll()
        while (message != null) {
            sendMessage(message)
            message = queue.poll()
        }
    }

    override suspend fun disconnect() {
        session?.close(CloseReason(CloseReason.Codes.NORMAL, "Client disconnecting"))
        session = null
    }
}
