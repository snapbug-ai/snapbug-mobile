package io.snapbug.sdk.debugfeedback.video

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP client for the video-draft endpoints on SnapbugDesktop.
 *
 * Uses [HttpURLConnection] to avoid adding Ktor/OkHttp dependency
 * to the SDK just for these 3 calls.
 */
internal class DraftApiClient {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class DraftUploadResponse(
        val draftId: String,
        val frames: List<String>,
        val transcript: String,
        val durationMs: Long,
    )

    /**
     * Uploads the recorded video + user-marked timestamps to Desktop's
     * `POST /draft` endpoint. Returns extracted frames list + transcript.
     */
    suspend fun uploadDraft(
        videoFile: File,
        userTimestampsMs: List<Long>,
    ): Result<DraftUploadResponse> = withContext(Dispatchers.IO) {
        val baseUrl = baseUrl() ?: return@withContext Result.failure(
            IllegalStateException("Snapbug not connected — cannot determine server URL"),
        )
        runCatching {
            val boundary = "----SnapbugDraft${System.currentTimeMillis()}"
            val url = URL("$baseUrl/draft")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 120_000  // Whisper can take a while
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            connection.outputStream.buffered().use { out ->
                // timestamps field
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"timestamps\"\r\n\r\n".toByteArray())
                @Suppress("JSON_FORMAT_REDUNDANT")
                val tsJson = "[${userTimestampsMs.joinToString(",")}]"
                out.write(tsJson.toByteArray())
                out.write("\r\n".toByteArray())

                // video file
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"video\"; filename=\"${videoFile.name}\"\r\n".toByteArray())
                out.write("Content-Type: video/mp4\r\n\r\n".toByteArray())
                videoFile.inputStream().use { it.copyTo(out) }
                out.write("\r\n".toByteArray())

                out.write("--$boundary--\r\n".toByteArray())
            }

            val responseCode = connection.responseCode
            val body = if (responseCode in 200..299) {
                connection.inputStream.bufferedReader().readText()
            } else {
                val err = connection.errorStream?.bufferedReader()?.readText() ?: "HTTP $responseCode"
                error("Draft upload failed: $err")
            }
            json.decodeFromString(DraftUploadResponse.serializer(), body)
        }
    }

    /**
     * Fetches a single extracted frame as PNG bytes.
     */
    suspend fun fetchFrame(
        draftId: String,
        frameId: String,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val baseUrl = baseUrl() ?: return@withContext Result.failure(
            IllegalStateException("Snapbug not connected"),
        )
        runCatching {
            val url = URL("$baseUrl/drafts/$draftId/frame/$frameId")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 30_000
            }
            if (connection.responseCode !in 200..299) {
                error("Frame fetch failed: HTTP ${connection.responseCode}")
            }
            connection.inputStream.readBytes()
        }
    }

    /**
     * Cancels/deletes an abandoned draft on the Desktop side.
     */
    suspend fun cancelDraft(draftId: String) = withContext(Dispatchers.IO) {
        val baseUrl = baseUrl() ?: return@withContext
        runCatching {
            val url = URL("$baseUrl/drafts/$draftId")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 5_000
                readTimeout = 5_000
            }
            connection.responseCode // trigger the request
        }
    }

    /**
     * Derives the HTTP base URL from the current Snapbug connection.
     * The WebSocket runs on port 9023, HTTP on 9024.
     *
     * The host comes from the live connection, same as the iOS client: hardcoding
     * `127.0.0.1` only ever reached the desktop through an `adb reverse` tunnel that
     * nothing sets up any more, so every QR/Wi-Fi pairing fell back to sending the raw
     * video with no extracted frames — and no frames means nothing to annotate.
     */
    private fun baseUrl(): String? {
        val instance = Snapbug.instance ?: return null
        val host = instance.serverAddress.takeIf { it.isNotBlank() } ?: return null
        // Desktop HTTP server is on port 9024 (SERVER_HTTP_PORT)
        return "http://$host:$HTTP_PORT"
    }

    private companion object {
        const val HTTP_PORT = 9024
    }
}
