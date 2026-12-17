package io.snapbug.sdk.lite

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Uploads a `.snapbug` package to the server inbox (`POST /api/inbox?reportId=…`), the only
 * delivery path `snapbug-lite` has. `sha256` is unused: the server does not ask for it.
 *
 * 2xx is [DeliveryOutcome.Delivered]; 4xx other than 408/429 is [DeliveryOutcome.Rejected]
 * (retrying cannot help); 3xx, 408, 429, 5xx and any [IOException] are transient
 * [DeliveryOutcome.Failed], and the package stays pending. Redirects are never followed.
 */
internal class HttpsPackageTransport(
    private val serverUrl: String,
    private val ingestKey: String,
    private val fs: FileSystem = SystemFileSystem,
    private val timeoutMs: Int = 30_000,
) : PackageTransport {

    override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome =
        withContext(Dispatchers.IO) {
            val connection = (buildUrl(reportId).openConnection() as HttpURLConnection)
            try {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.instanceFollowRedirects = false
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                // Never log the ingest key; it only ever goes into this request header.
                connection.setRequestProperty("X-Snapbug-Key", ingestKey)
                connection.setRequestProperty("Content-Type", "application/octet-stream")
                connection.setFixedLengthStreamingMode(size)

                writeBody(connection, pkg)

                val code = connection.responseCode
                drainQuietly(connection)
                LiteInbox.outcome(code, reportId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                DeliveryOutcome.Failed(e.message ?: e::class.simpleName ?: "io_error")
            } finally {
                connection.disconnect()
            }
        }

    private fun buildUrl(reportId: String): URL {
        val base = serverUrl.trimEnd('/')
        val encodedReportId = URLEncoder.encode(reportId, "UTF-8")
        return URL("$base/api/inbox?reportId=$encodedReportId")
    }

    private fun writeBody(connection: HttpURLConnection, pkg: Path) {
        fs.source(pkg).buffered().use { source ->
            connection.outputStream.use { out ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    val read = source.readAtMostTo(buffer, 0, buffer.size)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
        }
    }

    /** A connection whose stream is never consumed is never released back to the pool. */
    private fun drainQuietly(connection: HttpURLConnection) {
        runCatching {
            (connection.errorStream ?: connection.inputStream)?.use { stream ->
                val buffer = ByteArray(COPY_BUFFER)
                while (stream.read(buffer) != -1) {
                    // discard
                }
            }
        }
    }

    private companion object {
        const val COPY_BUFFER = 64 * 1024
    }
}
