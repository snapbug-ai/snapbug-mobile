package io.snapbug.sdk.myapplication

import io.snapbug.sdk.okhttp.websocket.sendWithSnapbug
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import io.snapbug.sdk.okhttp.websocket.listenWithSnapbug

class DummyWebsocketCaller(val client: OkHttpClient) {

    private var ws: WebSocket? = null

    fun connectToWebsocket() {
        val url = "wss://ws.postman-echo.com/raw"
        val request = Request.Builder()
            .url("wss://ws.postman-echo.com/raw")
            .build()
        val listener = object : WebSocketListener() {
            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                super.onClosed(webSocket, code, reason)
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                super.onClosing(webSocket, code, reason)
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?
            ) {
                super.onFailure(webSocket, t, response)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                super.onMessage(webSocket, text)
                println("websocket onMessage : $text")
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                super.onMessage(webSocket, bytes)
            }

            override fun onOpen(webSocket: WebSocket, response: Response) {
                super.onOpen(webSocket, response)
            }
        }
        this.ws = client.newWebSocket(
            request,
            listener.listenWithSnapbug(id = url),
        )
    }

    fun send(text: String) {
        ws?.sendWithSnapbug("\"$text\"")
    }

}
