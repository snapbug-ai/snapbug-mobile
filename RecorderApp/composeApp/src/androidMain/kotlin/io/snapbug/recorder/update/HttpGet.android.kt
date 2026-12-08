package io.snapbug.recorder.update

import java.net.HttpURLConnection
import java.net.URL

internal actual suspend fun httpGet(url: String): String? {
    return try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.requestMethod = "GET"
        connection.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    }
}
