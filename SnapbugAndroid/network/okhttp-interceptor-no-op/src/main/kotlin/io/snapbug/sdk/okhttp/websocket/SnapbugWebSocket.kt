package io.snapbug.sdk.okhttp.websocket

import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString


fun WebSocket.sendWithSnapbug(text: String) = this.send(text) // simple method call, adds no snapbug override
fun WebSocket.sendWithSnapbug(bytes: ByteString) = this.send(bytes) // simple method call, adds no snapbug override

fun WebSocketListener.listenWithSnapbug(id: String): WebSocketListener {
    return this
}