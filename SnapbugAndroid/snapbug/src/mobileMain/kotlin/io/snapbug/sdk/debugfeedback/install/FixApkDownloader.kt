// Методы загрузки APK у плагина закрыты `SnapbugMarker`: это внутренний протокол SDK.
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

/** Канал к демону для загрузки APK фикса: запрос куска и поток ответов. */
internal interface FixApkChannel {
    val chunks: Flow<FixApkChunk>
    suspend fun request(runId: String, offset: Long, length: Int)
}

internal fun SnapbugDebugFeedbackPlugin.asFixApkChannel(): FixApkChannel = object : FixApkChannel {
    override val chunks: Flow<FixApkChunk> get() = fixApkChunks
    override suspend fun request(runId: String, offset: Long, length: Int) = requestFixApkChunk(runId, offset, length)
}

/** Загрузка не удалась: [message] — причина для карточки фикса. */
internal class FixApkDownloadException(message: String) : Exception(message)

/**
 * Pull-загрузка APK фикса: `fixApkRead {runId, offset, length}` → `fixApkData {runId, offset, data}`.
 * Демон ничего не шлёт сам — телефон держит в полёте до [maxInFlight] запросов, поэтому поток
 * сам себя ограничивает и одинаково работает по DataChannel и через relay.
 *
 * Ответы сопоставляются по (`runId`, `offset`); кусок без ответа [chunkTimeoutMs] (или запрос,
 * который не ушёл — нет транспорта) запрашивается заново, всего [retries] повторов. `error` от
 * демона и кусок не той длины — окончательная неудача: повтор вернул бы то же самое.
 *
 * В [sink] куски уходят строго по порядку: вне очереди пришедшие ждут в памяти, не больше
 * [maxInFlight] × [chunkSize] байт.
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

    /** Качает [size] байт прогона [runId]; [onProgress] — сколько байт уже отдано в [sink]. */
    suspend fun download(
        runId: String,
        size: Long,
        sink: suspend (ByteArray) -> Unit,
        onProgress: (Long) -> Unit = {},
    ) = coroutineScope {
        val lock = Mutex()
        val waiters = HashMap<Long, CompletableDeferred<FixApkChunk>>()
        // Подписка до первого запроса: ответ не должен проскочить мимо.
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
