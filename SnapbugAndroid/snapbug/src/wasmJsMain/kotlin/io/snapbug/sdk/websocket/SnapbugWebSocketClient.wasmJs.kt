package io.snapbug.sdk.websocket

import io.snapbug.sdk.SnapbugLogger
import kotlinx.coroutines.suspendCancellableCoroutine
import org.khronos.webgl.Int8Array
import org.khronos.webgl.set
import org.w3c.dom.WebSocket
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual fun buildSnapbugWebSocketClient(): SnapbugWebSocketClient {
    return SnapbugWebSocketClientWasmJs()
}

private fun byteArrayToInt8Array(bytes: ByteArray): Int8Array {
    val array = Int8Array(bytes.size)
    for (i in bytes.indices) {
        array[i] = bytes[i]
    }
    return array
}

internal class SnapbugWebSocketClientWasmJs : SnapbugWebSocketClient {

    private var socket: WebSocket? = null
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
        if (socket != null) return

        SnapbugLogger.log("🔌 Trying to connect $url ...")
        suspendCancellableCoroutine { continuation ->
            val webSocket = WebSocket(url)

            webSocket.onopen = {
                socket = webSocket
                SnapbugLogger.log("✅ WebSocket connected at $url")
                if (continuation.isActive) continuation.resume(Unit)
            }

            webSocket.onmessage = { event ->
                val text = event.data.toString()
                SnapbugLogger.log("WEBSOCKET <----- received : $text")
                onMessageReceived(text)
            }

            webSocket.onerror = {
                SnapbugLogger.logError("❌ WebSocket error at $url", null)
                if (continuation.isActive) {
                    continuation.resumeWithException(IllegalStateException("WebSocket connection failed: $url"))
                }
            }

            webSocket.onclose = {
                SnapbugLogger.log("🔒 WebSocket closed")
                socket = null
                onClosed()
            }

            continuation.invokeOnCancellation { webSocket.close() }
        }
    }

    override suspend fun sendMessage(message: String): Boolean {
        val currentSocket = socket
        if (currentSocket == null || currentSocket.readyState != WebSocket.OPEN) {
            queue.add(message)
            SnapbugLogger.log("🕒 WebSocket not connected, message saved in the queue : $message")
            return false
        }

        return try {
            currentSocket.send(message)
            SnapbugLogger.log("WEBSOCKET ----> Sent : $message")
            true
        } catch (e: Throwable) {
            SnapbugLogger.logError("❌ Failed to send : ${e.message}", e)
            false
        }
    }

    override suspend fun sendMessageImmediate(message: String): Boolean {
        val currentSocket = socket ?: return false
        if (currentSocket.readyState != WebSocket.OPEN) return false
        return try {
            currentSocket.send(message)
            SnapbugLogger.log("WEBSOCKET ----> Sent immediate : $message")
            true
        } catch (e: Throwable) {
            SnapbugLogger.logError("❌ Failed to send immediate : ${e.message}", e)
            false
        }
    }

    override suspend fun sendBinaryMessage(data: ByteArray): Boolean {
        val currentSocket = socket ?: return false
        if (currentSocket.readyState != WebSocket.OPEN) return false
        return try {
            currentSocket.send(byteArrayToInt8Array(data).buffer)
            SnapbugLogger.log("WEBSOCKET ----> Sent binary (${data.size} bytes)")
            true
        } catch (e: Throwable) {
            SnapbugLogger.logError("❌ Failed to send binary: ${e.message}", e)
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

    /** Пакеты из браузерного SDK не отправляются: очередь пакетных кадров всегда пуста. */
    override fun queuedBytes(): Long = 0L

    /** Пакеты из браузерного SDK не отправляются: кадр пакета никогда не принимается. */
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false

    override suspend fun disconnect() {
        socket?.close()
        socket = null
    }
}
