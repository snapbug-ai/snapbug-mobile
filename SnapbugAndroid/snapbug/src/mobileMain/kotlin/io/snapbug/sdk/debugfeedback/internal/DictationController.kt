package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.annotation.VOICE_METER_POLL_MS
import io.snapbug.annotation.VoiceLevelHistory
import io.snapbug.sdk.debugfeedback.overlay.isConnectedToDesktop
import io.snapbug.sdk.plugins.debugfeedback.LiveDictationSession
import io.snapbug.sdk.plugins.debugfeedback.finishVoiceNote
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.TimeSource

/** One microphone client for a voice note: the platform recorder behind [DictationController]. */
internal interface DictationRecorder {
    /** Starts recording; [onPcm] gets PCM16 LE 16 kHz mono on the recording thread. False = could not start. */
    fun start(onPcm: ((ByteArray) -> Unit)?): Boolean

    /** Stops; the recorded file, or null (and nothing left on disk) when nothing was recorded. */
    fun stop(): String?

    /** Stops and deletes whatever was recorded. */
    fun cancel()

    /** Volume peak since the previous call, 0..1. */
    fun level(): Float
}

/** What a mic button and its field show. */
internal data class DictationUi(
    val recording: Boolean = false,
    /** Waiting for the text after Stop (the live final or the whole file). */
    val transcribing: Boolean = false,
    /** Live dictation runs: the field shows the recognized text as it comes and is read-only. */
    val live: Boolean = false,
    val seconds: Int = 0,
    val level: Float = 0f,
    /** Meter bars, oldest to newest. */
    val levels: List<Float> = emptyList(),
    /** The kept recording (only with `keepAudio`), and its length. */
    val audioPath: String? = null,
    val audioSeconds: Int = 0,
) {
    val locked: Boolean get() = live
}

/**
 * Voice input into a text field: record, show the live text while speaking (connected to the
 * desktop), then put the final text after what was typed. Without a live final (old desktop,
 * `unavailable`, timeout) the whole file is transcribed by the desktop; without a connection there
 * is no text at all — with [keepAudio] the recording still stays for the report.
 *
 * The field is reached only through [read] and [write]. While live, the field holds the text typed
 * before the recording plus the recognized text, so a send at any moment takes what is shown
 * ([stopKeepingShownText]). Call everything on the main thread; [scope] must run there too.
 */
internal class DictationController(
    private val scope: CoroutineScope,
    private val recorder: DictationRecorder,
    private val read: () -> String,
    private val write: (String) -> Unit,
    private val startLive: () -> LiveDictationSession?,
    private val connected: () -> Boolean,
    private val transcribeFile: suspend (path: String) -> String,
    private val deleteFile: (path: String) -> Unit,
    /** The sheet keeps the recording as the report's audio; plain text fields delete it. */
    private val keepAudio: Boolean = false,
    /** Between the typed text and the transcript. */
    private val separator: String = "\n",
    private val onStartFailed: () -> Unit = {},
    /** After Stop no text came (silence or a failure; the message is the desktop's reason, if any). */
    private val onNoText: (failure: String?) -> Unit = {},
    private val maxMs: Long = DICTATION_MAX_MS,
    private val pollMs: Long = VOICE_METER_POLL_MS,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val _state = MutableStateFlow(DictationUi())
    val state: StateFlow<DictationUi> = _state.asStateFlow()

    private val levels = VoiceLevelHistory()
    private var ticker: Job? = null
    private var live: LiveDictationSession? = null
    private var liveBase = ""
    private var liveJob: Job? = null
    private var audioPath: String? = null

    /** Bumped on every new/dropped recording so a late text of an old one is not inserted. */
    private var generation = 0

    val isRecording: Boolean get() = _state.value.recording

    fun toggle() {
        if (isRecording) stop() else start()
    }

    /** A new recording replaces the previous one; text already in the field stays. */
    fun start(): Boolean {
        if (isRecording) return false
        active?.takeIf { it !== this }?.stop()
        audioPath?.let(deleteFile)
        audioPath = null
        generation++
        // A previous live text still waiting for its final stays in the field as it is.
        clearLive()
        val session = startLive()
        if (!recorder.start(session?.let { s -> s::feed })) {
            session?.discard()
            _state.value = DictationUi()
            onStartFailed()
            return false
        }
        active = this
        if (session != null) {
            live = session
            liveBase = read()
            liveJob = scope.launch {
                session.text.collect { text -> if (text.isNotBlank()) write(joinTranscript(liveBase, text, separator)) }
            }
        }
        levels.clear()
        _state.value = DictationUi(recording = true, live = session != null, levels = levels.levels())
        val startedAt = timeSource.markNow()
        ticker = scope.launch {
            while (isActive) {
                delay(pollMs)
                val elapsed = startedAt.elapsedNow().inWholeMilliseconds
                // Cap: a forgotten recording must not record forever.
                if (elapsed >= maxMs) {
                    stop()
                    break
                }
                val level = recorder.level()
                levels.push(level)
                _state.update { it.copy(seconds = (elapsed / 1000).toInt(), level = level, levels = levels.levels()) }
            }
        }
        return true
    }

    /** Stops the recording; its text goes into the field when it comes. */
    fun stop() {
        if (!isRecording) return
        ticker?.cancel()
        ticker = null
        if (active === this) active = null
        val seconds = _state.value.seconds
        val path = recorder.stop()
        if (path == null) {
            dropLive()
            _state.value = DictationUi()
            return
        }
        if (keepAudio) audioPath = path
        _state.value = DictationUi(live = live != null, audioPath = audioPath, audioSeconds = if (keepAudio) seconds else 0)
        transcribe(path)
    }

    private fun transcribe(path: String) {
        val session = live
        if (session == null && !connected()) {
            if (!keepAudio) deleteFile(path)
            return
        }
        val gen = ++generation
        _state.update { it.copy(transcribing = true) }
        scope.launch {
            var failure: String? = null
            val text = try {
                // Live final if it came; otherwise the live text goes and the whole file is transcribed.
                finishVoiceNote(session, onFallback = {
                    if (gen == generation && live != null) {
                        write(liveBase)
                        clearLive()
                    }
                }) { transcribeFile(path) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                failure = t.message?.takeIf { it.isNotBlank() }
                null
            } finally {
                if (!keepAudio) deleteFile(path)
            }
            if (gen != generation) return@launch
            val wasLive = live != null
            val base = if (wasLive) liveBase else read()
            clearLive()
            _state.update { it.copy(transcribing = false) }
            if (!text.isNullOrBlank()) {
                write(joinTranscript(base, text.trim(), separator))
            } else {
                if (wasLive) write(base)
                onNoText(failure)
            }
        }
    }

    /**
     * Before a send: stops the recording and keeps exactly what the field shows now — text
     * dictated live so far goes out even though its final is not in yet.
     */
    fun stopKeepingShownText() {
        val wasLive = live != null
        val shown = read()
        stop()
        if (!wasLive) return
        generation++
        clearLive()
        _state.update { it.copy(transcribing = false) }
        if (read() != shown) write(shown)
    }

    /** The kept recording for the report; after this the controller no longer deletes it. */
    fun takeAudio(): String? {
        val path = audioPath
        audioPath = null
        _state.update { it.copy(audioPath = null) }
        return path
    }

    /** Drops the recording, its live text and any text still to come. */
    fun discard() {
        ticker?.cancel()
        ticker = null
        if (isRecording) recorder.cancel()
        if (active === this) active = null
        dropLive()
        generation++
        audioPath?.let(deleteFile)
        audioPath = null
        _state.value = DictationUi()
    }

    /** Ends live dictation without its result: the field goes back to the text before it. */
    private fun dropLive() {
        val session = live ?: return
        session.discard()
        write(liveBase)
        clearLive()
    }

    private fun clearLive() {
        liveJob?.cancel()
        liveJob = null
        live = null
        liveBase = ""
        _state.update { it.copy(live = false) }
    }

    private companion object {
        /** One microphone at a time: starting another field's mic stops this one. Main thread only. */
        var active: DictationController? = null
    }
}

/** Cap on one recording (the desktop's live session cap is the same). */
internal const val DICTATION_MAX_MS = 5 * 60_000L

/** Puts a transcript after the typed text, keeping it; [separator] goes between them. */
internal fun joinTranscript(current: String, transcript: String, separator: String): String =
    if (current.isBlank()) transcript else current + separator + transcript

/**
 * A [DictationController] wired to the SDK: live dictation over the desktop connection, the
 * whole-file path through [VoiceTranscriber].
 */
internal fun sdkDictationController(
    scope: CoroutineScope,
    recorder: DictationRecorder,
    read: () -> String,
    write: (String) -> Unit,
    keepAudio: Boolean = false,
    separator: String = "\n",
    onStartFailed: () -> Unit = {},
    onNoText: (failure: String?) -> Unit = {},
): DictationController = DictationController(
    scope = scope,
    recorder = recorder,
    read = read,
    write = write,
    startLive = VoiceTranscriber::startLive,
    connected = ::isConnectedToDesktop,
    transcribeFile = { path -> withContext(Dispatchers.IO) { VoiceTranscriber.transcribe(path) } },
    deleteFile = { path -> runCatching { SystemFileSystem.delete(Path(path), mustExist = false) } },
    keepAudio = keepAudio,
    separator = separator,
    onStartFailed = onStartFailed,
    onNoText = onNoText,
)
