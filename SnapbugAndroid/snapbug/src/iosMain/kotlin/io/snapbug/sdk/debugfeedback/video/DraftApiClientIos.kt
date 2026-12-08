@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.cinterop.BetaInteropApi::class,
)

package io.snapbug.sdk.debugfeedback.video

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.internal.currentTimeMillis
import io.snapbug.sdk.debugfeedback.internal.logError
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * HTTP client for the video-draft endpoints on SnapbugDesktop (port 9024).
 *
 * Uses [NSURLSession] to avoid pulling in Ktor or Alamofire as SDK
 * dependencies. Mirrors the wire protocol of the Android DraftApiClient.
 */
internal class DraftApiClientIos {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class DraftUploadResponse(
        val draftId: String,
        val frames: List<String>,
        val transcript: String,
        val durationMs: Long,
    )

    // ── Upload draft ────────────────────────────────────────────────────

    /**
     * Uploads the recorded video + user-marked timestamps to Desktop's
     * `POST /draft` endpoint. Returns extracted frames list + transcript.
     */
    suspend fun uploadDraft(
        videoFilePath: String,
        userTimestampsMs: List<Long>,
    ): Result<DraftUploadResponse> = runCatching {
        val baseUrl = baseUrl()
            ?: error("Snapbug not connected — cannot determine server URL")

        val boundary = "----SnapbugDraft${currentTimeMillis()}"
        val url = NSURL.URLWithString("$baseUrl/draft")
            ?: error("Invalid URL")

        val request = NSMutableURLRequest(uRL = url).apply {
            setHTTPMethod("POST")
            setValue(
                "multipart/form-data; boundary=$boundary",
                forHTTPHeaderField = "Content-Type",
            )
            setTimeoutInterval(120.0) // Whisper transcription can be slow
        }

        val body = buildMultipartBody(boundary, videoFilePath, userTimestampsMs)
        request.setHTTPBody(body)

        val data = executeRequest(request)
        val bodyString = NSString.create(data = data, encoding = NSUTF8StringEncoding)
            ?: error("Failed to decode response body")
        json.decodeFromString(DraftUploadResponse.serializer(), bodyString.toString())
    }

    // ── Fetch frame ─────────────────────────────────────────────────────

    /**
     * Fetches a single extracted frame as raw PNG bytes.
     */
    suspend fun fetchFrame(
        draftId: String,
        frameId: String,
    ): Result<ByteArray> = runCatching {
        val baseUrl = baseUrl() ?: error("Snapbug not connected")
        val url = NSURL.URLWithString("$baseUrl/drafts/$draftId/frame/$frameId")
            ?: error("Invalid URL")

        val request = NSMutableURLRequest(uRL = url).apply {
            setHTTPMethod("GET")
            setTimeoutInterval(30.0)
        }

        val nsData = executeRequest(request)
        nsData.toByteArray()
    }

    // ── Cancel draft ────────────────────────────────────────────────────

    /**
     * Cancels/deletes an abandoned draft on the Desktop side.
     */
    suspend fun cancelDraft(draftId: String) {
        val baseUrl = baseUrl() ?: return
        val url = NSURL.URLWithString("$baseUrl/drafts/$draftId") ?: return
        val request = NSMutableURLRequest(uRL = url).apply {
            setHTTPMethod("DELETE")
            setTimeoutInterval(5.0)
        }
        runCatching { executeRequest(request) }
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private fun baseUrl(): String? {
        val snapbug = try { Snapbug.instance } catch (_: Exception) { null } ?: return null
        return "http://${snapbug.serverAddress}:9024"
    }

    private fun buildMultipartBody(
        boundary: String,
        videoFilePath: String,
        timestamps: List<Long>,
    ): NSData {
        val body = NSMutableData()

        // timestamps field
        body.appendString("--$boundary\r\n")
        body.appendString("Content-Disposition: form-data; name=\"timestamps\"\r\n\r\n")
        body.appendString("[${timestamps.joinToString(",")}]")
        body.appendString("\r\n")

        // video file
        val videoData = NSData.dataWithContentsOfFile(videoFilePath)
            ?: error("Cannot read video file at $videoFilePath")
        val fileName = videoFilePath.substringAfterLast("/")
        body.appendString("--$boundary\r\n")
        body.appendString("Content-Disposition: form-data; name=\"video\"; filename=\"$fileName\"\r\n")
        body.appendString("Content-Type: video/mp4\r\n\r\n")
        body.appendData(videoData)
        body.appendString("\r\n")

        // closing boundary
        body.appendString("--$boundary--\r\n")

        return body
    }

    /**
     * Executes an [NSURLRequest] and suspends until the response arrives.
     */
    private suspend fun executeRequest(request: NSURLRequest): NSData =
        suspendCancellableCoroutine { cont ->
            val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
                when {
                    error != null ->
                        cont.resumeWithException(Exception(error.localizedDescription))
                    data == null ->
                        cont.resumeWithException(Exception("Empty response"))
                    else -> {
                        val httpResponse = response as? NSHTTPURLResponse
                        val code = httpResponse?.statusCode ?: 0
                        if (code in 200L..299L) {
                            cont.resume(data)
                        } else {
                            val errBody = NSString.create(data = data, encoding = NSUTF8StringEncoding)
                                ?: "HTTP $code"
                            cont.resumeWithException(Exception("HTTP $code: $errBody"))
                        }
                    }
                }
            }
            task.resume()
            cont.invokeOnCancellation { task.cancel() }
        }

    companion object {
        private const val TAG = "SnapbugDraftClient"
    }
}

// ── NSData extensions ───────────────────────────────────────────────────

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun NSMutableData.appendString(string: String) {
    val nsString = NSString.create(string = string)
    val data = nsString.dataUsingEncoding(NSUTF8StringEncoding) ?: return
    appendData(data)
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val length = this.length.toInt()
    if (length == 0) return byteArrayOf()
    val bytes = ByteArray(length)
    bytes.usePinned { pinned ->
        this.getBytes(pinned.addressOf(0), length.toULong())
    }
    return bytes
}

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    val result = NSMutableData()
    usePinned { pinned ->
        result.appendBytes(pinned.addressOf(0), size.toULong())
    }
    return result
}
