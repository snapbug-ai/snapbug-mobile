package io.snapbug.sdk.core

internal interface SnapbugMessageSender {
    suspend fun send(plugin: String, method: String, body: String)

    suspend fun sendImmediate(plugin: String, method: String, body: String) = send(plugin, method, body)
}
