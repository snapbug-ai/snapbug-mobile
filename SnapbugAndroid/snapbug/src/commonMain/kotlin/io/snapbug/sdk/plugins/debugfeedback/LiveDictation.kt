@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugMessageSender
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 16 kHz mono PCM16: 250 ms of audio per `dictationAudio` message. */
internal const val DICTATION_CHUNK_BYTES = 8_000

/** How long after Stop the phone waits for the live `final` before falling back to the whole-file path. */
internal const val DICTATION_FINAL_TIMEOUT_MS = 10_000L

/** `dictationText` from the daemon. Terminal when [final], [error] or [unavailable] is set. */
@Serializable
internal data class DictationTextBody(
    val sessionId: String,
    val committed: String = "",
    val partial: String = "",
    val final: Boolean = false,
    val error: String? = null,
    val unavailable: String? = null,
    val percent: Int? = null,
) {
    val terminal: Boolean get() = final || error != null || unavailable != null

    /** What the field shows while speaking: the committed text, then the open phrase. */
    val shownText: String get() = joinDictation(committed, partial)
}

internal fun joinDictation(committed: String, partial: String): String {
    val c = committed.trim()
    val p = partial.trim()
    return when {
        c.isEmpty() -> p
        p.isEmpty() -> c
        else -> "$c $p"
    }
}

/** The phone side of the live dictation wire protocol (plugin `debugFeedback`). */
internal interface DictationChannel {
    /** Every `dictationText` received, for all sessions. */
    val texts: Flow<DictationTextBody>
    suspend fun start(sessionId: String, lang: String?)
    suspend fun audio(sessionId: String, seq: Long, pcm: ByteArray)
    suspend fun stop(sessionId: String)
}

@Serializable
private data class DictationStartBody(val sessionId: String, val lang: String? = null)

@Serializable
private data class DictationAudioBody(val sessionId: String, val seq: Long, val pcm: String)

@Serializable
private data class DictationStopBody(val sessionId: String)

/**
 * Sends the dictation messages with [SnapbugMessageSender.sendImmediate]: audio replayed from the
 * offline queue after a reconnect would reach a session the daemon already dropped.
 */
internal class ProtocolDictationChannel(private val sender: SnapbugMessageSender) : DictationChannel {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val _texts = MutableSharedFlow<DictationTextBody>(extraBufferCapacity = 64)
    override val texts: Flow<DictationTextBody> = _texts.asSharedFlow()

    fun onDictationText(body: String) {
        runCatching { json.decodeFromString(DictationTextBody.serializer(), body) }
            .onSuccess { _texts.tryEmit(it) }
            .onFailure { SnapbugLogger.logError("DebugFeedback: failed to parse dictationText", it) }
    }

    override suspend fun start(sessionId: String, lang: String?) = send(
        Protocol.FromDevice.DebugFeedback.Method.DictationStart,
        json.encodeToString(DictationStartBody.serializer(), DictationStartBody(sessionId, lang?.takeIf { it.isNotBlank() })),
    )

    override suspend fun audio(sessionId: String, seq: Long, pcm: ByteArray) = send(
        Protocol.FromDevice.DebugFeedback.Method.DictationAudio,
        json.encodeToString(
            DictationAudioBody.serializer(),
            DictationAudioBody(sessionId, seq, kotlin.io.encoding.Base64.encode(pcm)),
        ),
    )

    override suspend fun stop(sessionId: String) = send(
        Protocol.FromDevice.DebugFeedback.Method.DictationStop,
        json.encodeToString(DictationStopBody.serializer(), DictationStopBody(sessionId)),
    )

    private suspend fun send(method: String, body: String) {
        sender.sendImmediate(plugin = Protocol.FromDevice.DebugFeedback.Plugin, method = method, body = body)
    }
}

/**
 * One live recording: [feed] takes PCM16 LE 16 kHz mono from the recorder thread in any sizes,
 * it goes out in [DICTATION_CHUNK_BYTES] messages numbered from 0, and [text] follows the daemon's
 * `committed + partial`. [finish] ends it and returns the live final, or null when the caller must
 * fall back to transcribing the whole file (daemon answered `unavailable`/`error`, a send failed,
 * or no `final` within [finalTimeoutMs] — an old daemon never answers at all).
 */
internal class LiveDictationSession(
    val sessionId: String,
    private val channel: DictationChannel,
    parentScope: CoroutineScope,
    private val lang: String? = null,
    private val finalTimeoutMs: Long = DICTATION_FINAL_TIMEOUT_MS,
    private val chunkBytes: Int = DICTATION_CHUNK_BYTES,
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val input = Channel<ByteArray>(Channel.UNLIMITED)
    private val terminal = CompletableDeferred<DictationTextBody>()
    private val _text = MutableStateFlow("")
    @kotlin.concurrent.Volatile
    private var discarded = false

    /** `committed + " " + partial` as it arrives; empty until the first text. */
    val text: StateFlow<String> = _text.asStateFlow()

    // Subscribed before `dictationStart` goes out (UNDISPATCHED), so the first answer is never missed.
    private val listener = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        channel.texts
            .filter { it.sessionId == sessionId }
            .takeWhile { body ->
                if (!body.terminal) _text.value = body.shownText
                else {
                    if (body.final) _text.value = body.shownText
                    terminal.complete(body)
                }
                !body.terminal
            }
            .collect {}
    }

    private val pump = scope.launch {
        try {
            channel.start(sessionId, lang)
            var seq = 0L
            val pending = ByteArrayBuilder(chunkBytes * 2)
            for (bytes in input) {
                if (terminal.isCompleted || discarded) continue
                pending.append(bytes)
                while (pending.size >= chunkBytes) {
                    channel.audio(sessionId, seq++, pending.take(chunkBytes))
                }
            }
            if (!discarded && !terminal.isCompleted && pending.size > 0) {
                // A PCM16 chunk must hold whole samples.
                val even = pending.size - pending.size % 2
                if (even > 0) channel.audio(sessionId, seq, pending.take(even))
            }
            if (!terminal.isCompleted) channel.stop(sessionId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            SnapbugLogger.logError("DebugFeedback: live dictation send failed", t)
            terminal.complete(DictationTextBody(sessionId, error = "send_failed"))
        }
    }

    /** Thread-safe; ignored after [finish]/[discard]. */
    fun feed(pcm: ByteArray) {
        if (pcm.isNotEmpty()) input.trySend(pcm.copyOf())
    }

    /** Stops the recording's stream and waits for the live result; null = use the whole-file path. */
    suspend fun finish(): String? {
        input.close()
        val body = try {
            withTimeoutOrNull(finalTimeoutMs) {
                pump.join()
                terminal.await()
            }
        } finally {
            job.cancel()
        }
        return body?.takeIf { it.final }?.committed?.trim()
    }

    /** The recording was dropped: tell the daemon to end the session, ignore whatever comes back. */
    fun discard() {
        discarded = true
        listener.cancel()
        input.close()
        pump.invokeOnCompletion { job.cancel() }
    }
}

/**
 * The voice note's text after Stop: the live final when [live] produced one, otherwise
 * [onFallback] runs and the existing whole-file path [transcribeFile] answers.
 */
internal suspend fun finishVoiceNote(
    live: LiveDictationSession?,
    onFallback: () -> Unit = {},
    transcribeFile: suspend () -> String,
): String {
    val liveFinal = live?.finish()
    if (liveFinal != null) return liveFinal
    if (live != null) onFallback()
    return transcribeFile()
}

/** Growable byte buffer; [take] removes from the front. */
private class ByteArrayBuilder(initial: Int) {
    private var data = ByteArray(initial)
    var size = 0
        private set

    fun append(bytes: ByteArray) {
        if (size + bytes.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + bytes.size))
        bytes.copyInto(data, size)
        size += bytes.size
    }

    fun take(n: Int): ByteArray {
        val out = data.copyOfRange(0, n)
        data.copyInto(data, 0, n, size)
        size -= n
        return out
    }
}
