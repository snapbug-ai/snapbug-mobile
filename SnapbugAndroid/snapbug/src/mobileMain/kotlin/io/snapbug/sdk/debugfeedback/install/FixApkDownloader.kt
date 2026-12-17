// The plugin's APK download methods are gated by `SnapbugMarker`: it's an internal SDK protocol.
@file:OptIn(SnapbugMarker::class)

package io.snapbug.sdk.debugfeedback.install

import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.debugfeedback.FixApkChunk
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Channel for downloading the fix APK: chunk requests and the response stream. */
internal interface FixApkChannel {
    val chunks: Flow<FixApkChunk>
    suspend fun request(runId: String, offset: Long, length: Int)
}

internal fun SnapbugDebugFeedbackPlugin.asFixApkChannel(): FixApkChannel = object : FixApkChannel {
    override val chunks: Flow<FixApkChunk> get() = fixApkChunks
    override suspend fun request(runId: String, offset: Long, length: Int) = requestFixApkChunk(runId, offset, length)
}

/** Download failed: [message] is the reason shown on the fix card. */
internal class FixApkDownloadException(message: String) : Exception(message)

/**
 * Pull download of the fix APK: `fixApkRead {runId, offset, length}` → `fixApkData {runId, offset, data}`.
 * The desktop never sends on its own; the phone keeps up to [maxInFlight] requests in flight, so the
 * stream throttles itself and works the same over a DataChannel and via relay.
 *
 * Responses are matched by (`runId`, `offset`); a chunk with no response within [chunkTimeoutMs]
 * (or a request that couldn't be sent — no transport) is re-requested, up to [retries] times. An
 * `error` response or a chunk of the wrong length is a final failure: a retry would return the same.
 *
 * Chunks go to [sink] strictly in order: out-of-order ones wait in memory, at most
 * [maxInFlight] × [chunkSize] bytes.
 */
internal class FixApkDownloader(
    private val channel: FixApkChannel,
    private val chunkSize: Int = CHUNK_SIZE,
    private val maxInFlight: Int = MAX_IN_FLIGHT,
    private val chunkTimeoutMs: Long = CHUNK_TIMEOUT_MS,
    private val retries: Int = CHUNK_RETRIES,
) {
    init {
        require(chunkSize > 0) { "chunkSize must be positive" }
        require(maxInFlight > 0) { "maxInFlight must be positive" }
    }

    /** Downloads [size] bytes of run [runId]; [onProgress] gets the bytes already written to [sink]. */
    suspend fun download(
        runId: String,
        size: Long,
        sink: suspend (ByteArray) -> Unit,
        onProgress: (Long) -> Unit = {},
    ) = coroutineScope {
        val lock = Mutex()
        val waiters = HashMap<Long, CompletableDeferred<FixApkChunk>>()
        // Subscribe before the first request so no response slips by.
        val router = launch(start = CoroutineStart.UNDISPATCHED) {
            channel.chunks.collect { c ->
                if (c.runId == runId) lock.withLock { waiters[c.offset] }?.complete(c)
            }
        }

        suspend fun fetch(offset: Long, length: Int): ByteArray {
            var lastFailure = "timeout"
            repeat(retries + 1) {
                val reply = CompletableDeferred<FixApkChunk>()
                lock.withLock { waiters[offset] = reply }
                try {
                    channel.request(runId, offset, length)
                    val chunk = withTimeoutOrNull(chunkTimeoutMs) { reply.await() }
                    if (chunk != null) {
                        chunk.error?.let { throw FixApkDownloadException(it) }
                        val data = chunk.data ?: throw FixApkDownloadException("empty chunk at $offset")
                        if (data.size != length) {
                            throw FixApkDownloadException("chunk at $offset: ${data.size} bytes, expected $length")
                        }
                        return data
                    }
                    lastFailure = "timeout"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FixApkDownloadException) {
                    throw e
                } catch (t: Throwable) {
                    lastFailure = t.message ?: t::class.simpleName.orEmpty()
                } finally {
                    lock.withLock { if (waiters[offset] === reply) waiters.remove(offset) }
                }
            }
            throw FixApkDownloadException("chunk at $offset: $lastFailure")
        }

        try {
            var next = 0L
            var written = 0L
            val window = ArrayDeque<Deferred<ByteArray>>()
            while (next < size || window.isNotEmpty()) {
                while (next < size && window.size < maxInFlight) {
                    val offset = next
                    val length = minOf(chunkSize.toLong(), size - offset).toInt()
                    window.addLast(async { fetch(offset, length) })
                    next += length
                }
                val data = window.removeFirst().await()
                sink(data)
                written += data.size
                onProgress(written)
            }
        } finally {
            router.cancel()
        }
    }

    companion object {
        const val CHUNK_SIZE = 524_288
        const val MAX_IN_FLIGHT = 4
        const val CHUNK_TIMEOUT_MS = 15_000L
        const val CHUNK_RETRIES = 3
    }
}
