package io.snapbug.sdk.debugfeedback.install

import io.snapbug.sdk.plugins.debugfeedback.FixApkChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FixApkDownloaderTest {
    // 10 chunks of 100 bytes and a 37-byte tail.
    private val apk = ByteArray(1_037) { (it % 251).toByte() }

    /** In-memory desktop: [reply] decides what to answer to the n-th (zero-based) request for chunk [offset]. */
    private class FakeDaemon(
        private val scope: CoroutineScope,
        private val bytes: ByteArray,
        private val reply: FakeDaemon.(offset: Long, attempt: Int) -> Reply = { _, _ -> Reply.Data() },
    ) : FixApkChannel {
        sealed interface Reply {
            data class Data(val delayMs: Long = 0, val runId: String = "run-1", val trim: Int = 0) : Reply
            data object Silence : Reply
            data class Error(val message: String) : Reply
            data object Unreachable : Reply
        }

        override val chunks = MutableSharedFlow<FixApkChunk>(extraBufferCapacity = 64)
        val requests = mutableListOf<Long>()
        var inFlight = 0
        var maxInFlight = 0

        override suspend fun request(runId: String, offset: Long, length: Int) {
            val attempt = requests.count { it == offset }
            requests += offset
            when (val r = reply(offset, attempt)) {
                is Reply.Unreachable -> throw IllegalStateException("not connected")
                is Reply.Silence -> Unit
                is Reply.Error -> chunks.emit(FixApkChunk(runId, offset, null, r.message))
                is Reply.Data -> {
                    inFlight++
                    maxInFlight = maxOf(maxInFlight, inFlight)
                    scope.launch {
                        delay(r.delayMs)
                        inFlight--
                        val data = bytes.copyOfRange(offset.toInt(), offset.toInt() + length - r.trim)
                        chunks.emit(FixApkChunk(r.runId, offset, data, null))
                    }
                }
            }
        }
    }

    private fun downloader(channel: FixApkChannel) =
        FixApkDownloader(channel, chunkSize = 100, maxInFlight = 4, chunkTimeoutMs = 1_000, retries = 3)

    private suspend fun FixApkDownloader.collect(progress: MutableList<Long> = mutableListOf()): ByteArray {
        val out = mutableListOf<Byte>()
        download("run-1", apk.size.toLong(), sink = { out += it.toList() }, onProgress = { progress += it })
        return out.toByteArray()
    }

    @Test
    fun `chunks answered out of order are written in order with at most four in flight`() = runTest {
        // The smaller the offset, the later the reply: each window arrives in reverse order.
        val daemon = FakeDaemon(this, apk) { offset, _ -> FakeDaemon.Reply.Data(delayMs = 500 - offset / 3) }
        val progress = mutableListOf<Long>()
        assertContentEquals(apk, downloader(daemon).collect(progress))
        assertEquals((0L until 1_037L step 100).toList(), daemon.requests)
        assertTrue(daemon.maxInFlight <= 4, "in flight: ${daemon.maxInFlight}")
        assertEquals(1_037L, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun `a chunk without an answer is requested again`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, attempt ->
            if (offset == 300L && attempt == 0) FakeDaemon.Reply.Silence else FakeDaemon.Reply.Data()
        }
        assertContentEquals(apk, downloader(daemon).collect())
        assertEquals(2, daemon.requests.count { it == 300L })
    }

    @Test
    fun `a request that cannot be sent is retried`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, attempt ->
            if (offset == 0L && attempt < 2) FakeDaemon.Reply.Unreachable else FakeDaemon.Reply.Data()
        }
        assertContentEquals(apk, downloader(daemon).collect())
        assertEquals(3, daemon.requests.count { it == 0L })
    }

    @Test
    fun `gives up after three retries`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, _ ->
            if (offset == 500L) FakeDaemon.Reply.Silence else FakeDaemon.Reply.Data()
        }
        assertFailsWith<FixApkDownloadException> { downloader(daemon).collect() }
        assertEquals(4, daemon.requests.count { it == 500L })
    }

    @Test
    fun `daemon error fails at once without retries`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, _ ->
            if (offset == 0L) FakeDaemon.Reply.Error("run not found") else FakeDaemon.Reply.Data()
        }
        val e = assertFailsWith<FixApkDownloadException> { downloader(daemon).collect() }
        assertEquals("run not found", e.message)
        assertEquals(1, daemon.requests.count { it == 0L })
    }

    @Test
    fun `a chunk of the wrong length fails`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, _ -> FakeDaemon.Reply.Data(trim = if (offset == 200L) 1 else 0) }
        assertFailsWith<FixApkDownloadException> { downloader(daemon).collect() }
    }

    @Test
    fun `answers for another run are ignored`() = runTest {
        val daemon = FakeDaemon(this, apk) { offset, attempt ->
            if (offset == 100L && attempt == 0) FakeDaemon.Reply.Data(runId = "run-0") else FakeDaemon.Reply.Data()
        }
        assertContentEquals(apk, downloader(daemon).collect())
        assertEquals(2, daemon.requests.count { it == 100L })
    }

    @Test
    fun `empty apk needs no requests`() = runTest {
        val daemon = FakeDaemon(this, apk)
        var written = 0
        FixApkDownloader(daemon).download("run-1", 0, sink = { written += it.size })
        assertEquals(0, written)
        assertEquals(emptyList(), daemon.requests)
    }
}
