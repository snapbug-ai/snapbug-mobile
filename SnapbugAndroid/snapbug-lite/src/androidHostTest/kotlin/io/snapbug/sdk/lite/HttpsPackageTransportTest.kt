package io.snapbug.sdk.lite

import com.sun.net.httpserver.HttpServer
import io.snapbug.reportcore.DeliveryOutcome
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Drives [HttpsPackageTransport] against a real loopback `com.sun.net.httpserver.HttpServer`
 * (JDK, no extra test dependency) instead of mocking `HttpURLConnection` — the exact bytes,
 * query string and header sent on the wire are what matters here.
 */
class HttpsPackageTransportTest {

    private fun tempPackage(bytes: ByteArray): Path {
        val dir = Path(
            SystemTemporaryDirectory,
            "snapbug-lite-transport-test-${Random.nextLong().toULong().toString(16)}",
        )
        SystemFileSystem.createDirectories(dir)
        val file = Path(dir, "pkg.snapbug")
        SystemFileSystem.sink(file).buffered().use { it.write(bytes) }
        return file
    }

    private class RecordedRequest(
        val method: String,
        val pathWithQuery: String,
        val ingestKeyHeader: String?,
        val body: ByteArray,
    )

    /** Handler reads the whole body (so fixed-length streaming on the client side always
     *  completes) before responding with [responseCode] — matches how a real inbox endpoint
     *  behaves and keeps every case below deterministic. */
    private fun startServer(responseCode: Int, onRequest: (RecordedRequest) -> Unit = {}): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/inbox") { exchange ->
            val body = exchange.requestBody.readBytes()
            onRequest(
                RecordedRequest(
                    method = exchange.requestMethod,
                    pathWithQuery = exchange.requestURI.path + "?" + exchange.requestURI.rawQuery,
                    ingestKeyHeader = exchange.requestHeaders.getFirst("X-Snapbug-Key"),
                    body = body,
                ),
            )
            exchange.sendResponseHeaders(responseCode, -1)
            exchange.close()
        }
        server.start()
        return server
    }

    @Test
    fun success_mapsToDeliveredAndSendsExpectedRequest(): Unit = runTest {
        val content = "hello snapbug".encodeToByteArray()
        val pkg = tempPackage(content)
        var captured: RecordedRequest? = null
        val server = startServer(201) { captured = it }
        try {
            val transport = HttpsPackageTransport(
                serverUrl = "http://127.0.0.1:${server.address.port}/",
                ingestKey = "sb_pub_test",
            )
            val outcome = transport.deliver("r1", pkg, content.size.toLong(), "unused-sha")

            val delivered = assertIs<DeliveryOutcome.Delivered>(outcome)
            assertEquals("r1", delivered.taskId)
            assertEquals("POST", captured?.method)
            assertEquals("/api/inbox?reportId=r1", captured?.pathWithQuery)
            assertEquals("sb_pub_test", captured?.ingestKeyHeader)
            assertTrue(content.contentEquals(captured?.body))
        } finally {
            server.stop(0)
        }
    }

    private suspend fun deliverWithCode(code: Int): DeliveryOutcome {
        val content = "payload".encodeToByteArray()
        val pkg = tempPackage(content)
        val server = startServer(code)
        try {
            val transport = HttpsPackageTransport(
                serverUrl = "http://127.0.0.1:${server.address.port}",
                ingestKey = "sb_pub_test",
            )
            return transport.deliver("r2", pkg, content.size.toLong(), "unused-sha")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun httpBadRequest_mapsToRejected(): Unit = runTest {
        assertIs<DeliveryOutcome.Rejected>(deliverWithCode(400))
    }

    @Test
    fun httpUnauthorized_mapsToRejected(): Unit = runTest {
        assertIs<DeliveryOutcome.Rejected>(deliverWithCode(401))
    }

    @Test
    fun httpPayloadTooLarge_mapsToRejected(): Unit = runTest {
        assertIs<DeliveryOutcome.Rejected>(deliverWithCode(413))
    }

    @Test
    fun httpRequestTimeout_mapsToFailed(): Unit = runTest {
        assertIs<DeliveryOutcome.Failed>(deliverWithCode(408))
    }

    @Test
    fun httpTooManyRequests_mapsToFailed(): Unit = runTest {
        assertIs<DeliveryOutcome.Failed>(deliverWithCode(429))
    }

    @Test
    fun httpServerError_mapsToFailed(): Unit = runTest {
        assertIs<DeliveryOutcome.Failed>(deliverWithCode(500))
    }

    @Test
    fun serverStopped_mapsToFailed(): Unit = runTest {
        val content = "payload".encodeToByteArray()
        val pkg = tempPackage(content)
        val server = startServer(201)
        val port = server.address.port
        server.stop(0)

        val transport = HttpsPackageTransport(
            serverUrl = "http://127.0.0.1:$port",
            ingestKey = "sb_pub_test",
        )
        val outcome = transport.deliver("r3", pkg, content.size.toLong(), "unused-sha")
        assertIs<DeliveryOutcome.Failed>(outcome)
    }

    @Test
    fun httpRedirect_mapsToFailedWithPlainHttpCodeAndIsNeverFollowed(): Unit = runTest {
        val content = "payload".encodeToByteArray()
        val pkg = tempPackage(content)
        var requestCount = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/inbox") { exchange ->
            requestCount++
            exchange.requestBody.readBytes()
            // A target the client must NEVER hit — if redirects were followed, requestCount
            // above would become 2 and this test would fail on that assertion.
            exchange.responseHeaders.add("Location", "/api/inbox?reportId=should-not-be-fetched")
            exchange.sendResponseHeaders(301, -1)
            exchange.close()
        }
        server.start()
        try {
            val transport = HttpsPackageTransport(
                serverUrl = "http://127.0.0.1:${server.address.port}",
                ingestKey = "sb_pub_test",
            )
            val outcome = transport.deliver("r4", pkg, content.size.toLong(), "unused-sha")

            val failed = assertIs<DeliveryOutcome.Failed>(outcome)
            assertEquals("http_301", failed.error)
            assertEquals(1, requestCount, "a 3xx response must not be followed")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun reportIdNeedingPercentEncoding_arrivesAtServerDecodedToTheSameString(): Unit = runTest {
        val content = "payload".encodeToByteArray()
        val pkg = tempPackage(content)
        val reportId = "a b/c&d"
        var decodedReportId: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/inbox") { exchange ->
            exchange.requestBody.readBytes()
            val rawQuery = exchange.requestURI.rawQuery.orEmpty()
            val rawReportId = rawQuery.removePrefix("reportId=")
            decodedReportId = URLDecoder.decode(rawReportId, "UTF-8")
            exchange.sendResponseHeaders(201, -1)
            exchange.close()
        }
        server.start()
        try {
            val transport = HttpsPackageTransport(
                serverUrl = "http://127.0.0.1:${server.address.port}",
                ingestKey = "sb_pub_test",
            )
            transport.deliver(reportId, pkg, content.size.toLong(), "unused-sha")

            assertEquals(reportId, decodedReportId)
        } finally {
            server.stop(0)
        }
    }
}
