package io.snapbug.sdk.myapplication.n2n

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class SnapbugTestApi(
    private val baseUrl: String = "http://10.0.2.2:9090",
    /**
     * The daemon's API token (`~/.snapbug/api-token` on the host) — every /api call needs it.
     * run-n2n-android.sh passes it as the `snapbugApiToken` instrumentation argument.
     */
    private val apiToken: String? = InstrumentationRegistry.getArguments().getString("snapbugApiToken"),
) {
    fun reset() {
        request(
            method = "POST",
            path = "/api/test/reset",
        )
    }

    fun waitForMessage(
        plugin: String,
        method: String,
        bodyContains: String,
        packageName: String,
        timeoutMs: Long = 20_000L,
    ): TestMessageResult {
        val url = Uri.parse("$baseUrl/api/test/messages/wait").buildUpon()
            .appendQueryParameter("plugin", plugin)
            .appendQueryParameter("method", method)
            .appendQueryParameter("bodyContains", bodyContains)
            .appendQueryParameter("packageName", packageName)
            .appendQueryParameter("timeoutMs", timeoutMs.toString())
            .build()
            .toString()

        val response = request(
            method = "GET",
            absoluteUrl = url,
        )

        return TestMessageResult(JSONObject(response))
    }

    private fun request(
        method: String,
        path: String? = null,
        absoluteUrl: String? = null,
    ): String {
        val target = absoluteUrl ?: "$baseUrl$path"
        val connection = URL(target).openConnection() as HttpURLConnection
        connection.requestMethod = method
        apiToken?.takeIf { it.isNotBlank() }?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        connection.connectTimeout = 5_000
        connection.readTimeout = 25_000
        connection.doInput = true

        return try {
            val stream = if (connection.responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                reader.readText()
            }
        } finally {
            connection.disconnect()
        }
    }
}

class TestMessageResult(
    private val json: JSONObject,
) {
    val matched: Boolean
        get() = json.getBoolean("matched")

    val body: String?
        get() = json.optJSONObject("message")?.optString("body")
}
