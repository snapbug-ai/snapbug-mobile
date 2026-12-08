package io.snapbug.recorder.connection

import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.toAnnotation
import io.snapbug.sdk.debugfeedback.SnapbugReports
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionError
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedback
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.startSnapbug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Adapter that wraps the Snapbug SDK for use by RecorderApp.
 * Replaces the old DesktopConnection — delegates connection management
 * and bug report sending to the SDK (reports go through [SnapbugReports]).
 */
class RecorderSdkConnection(
    private val context: SnapbugContext,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<DesktopConnectionState>(DesktopConnectionState.Disconnected)
    private var stateCollectionJob: Job? = null

    /** Set by a refused room code, cleared once a code connects or the user tries another. */
    private var roomNotFound = false

    private val snapbug: Snapbug? get() = try { Snapbug.instance } catch (_: Throwable) { null }

    val state: StateFlow<DesktopConnectionState> = _state

    init {
        // The SDK is started in RecorderApplication before this adapter is created,
        // so mirror the global connection state from construction — not only after
        // connectWithInfo(). Without this the indicator would always read Disconnected.
        snapbug?.let { observeSdkState(it) }
    }

    private fun observeSdkState(sdk: Snapbug) {
        stateCollectionJob?.cancel()
        stateCollectionJob = scope.launch {
            launch {
                sdk.connectionEvents.collect { event ->
                    if (event != SnapbugConnectionError.RoomNotFound) return@collect
                    roomNotFound = true
                    _state.value = _state.value.keepingRoomNotFound(roomNotFound = true)
                }
            }
            sdk.connectionState.collect { sdkState ->
                val mapped = sdkState.toDesktopConnectionState()
                if (mapped is DesktopConnectionState.Connected) roomNotFound = false
                _state.value = mapped.keepingRoomNotFound(roomNotFound)
            }
        }
    }

    fun connectWithInfo(info: ConnectionInfo) {
        roomNotFound = false
        _state.value = DesktopConnectionState.Connecting
        val existing = snapbug
        if (existing != null) {
            existing.updateRelay(
                relayHost = info.relayHost,
                roomCode = info.roomCode,
                serverHost = info.host,
                relayToken = io.snapbug.recorder.auth.AuthManager.current?.currentAccessToken(),
            )
            observeSdkState(existing)
        } else {
            try {
                startSnapbug(context) {
                    serverHost = info.host
                    relayHost = info.relayHost
                    roomCode = info.roomCode
                    relayToken = io.snapbug.recorder.auth.AuthManager.current?.currentAccessToken()
                    install(SnapbugDebugFeedback)
                }
            } catch (e: Throwable) {
                _state.value = DesktopConnectionState.Error("SDK init failed: ${e.message}")
                return
            }
            val sdk = snapbug
            if (sdk != null) {
                observeSdkState(sdk)
            } else {
                _state.value = DesktopConnectionState.Error("Failed to initialize SDK")
            }
        }
    }

    fun disconnect() {
        snapbug?.disconnect()
    }

    /**
     * Сохраняет отчёт пакетом `.snapbug` через SDK ([SnapbugReports]): подключение не
     * нужно, очередь SDK отправит пакет, когда инспектор будет на связи.
     *
     * @param screenshots все картинки по порядку; разметка [annotations] относится к первой.
     * @param annotations разметка первой картинки в нормализованных координатах; переводится
     *   в пиксели картинки [imageWidth]×[imageHeight]. Без размера картинки SDK её отбрасывает.
     * @param videoPath записанный `.mp4` (в нём и дорожка микрофона, которую инспектор
     *   расшифровывает). Файлы [videoPath] и [audioPath] SDK удаляет после сборки.
     * @param keyPositionsMs отметки времени, поставленные при просмотре видео.
     * @return итог сборки; [SnapbugReports.Result.Failed.reason] — только для лога.
     */
    suspend fun sendBugReport(
        screenshots: List<ByteArray>,
        description: String? = null,
        audioPath: String? = null,
        annotations: List<AnnotationData> = emptyList(),
        imageWidth: Int = 0,
        imageHeight: Int = 0,
        videoPath: String? = null,
        keyPositionsMs: List<Long> = emptyList(),
    ): SnapbugReports.Result {
        SnapbugLogger.log(
            "RecorderSdkConnection.sendBugReport connected=${isConnected()} screenshots=${screenshots.size} hasDescription=${!description.isNullOrBlank()} hasAudio=${audioPath != null} hasVideo=${videoPath != null} annotations=${annotations.size}"
        )
        val result = SnapbugReports.submit(
            description = description.orEmpty(),
            screenshots = screenshots,
            annotations = annotations.map { it.toAnnotation(imageWidth.toFloat(), imageHeight.toFloat()) },
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            videoPath = videoPath,
            audioPath = audioPath,
            keyPositionsMs = keyPositionsMs,
        )
        when (result) {
            is SnapbugReports.Result.Saved ->
                SnapbugLogger.log("RecorderSdkConnection.sendBugReport saved reportId=${result.reportId}")
            is SnapbugReports.Result.Failed ->
                SnapbugLogger.log("RecorderSdkConnection.sendBugReport not saved: ${result.reason}")
        }
        return result
    }

    /**
     * Uploads a recorded voice note to the inspector and returns the transcribed text.
     * Recognition runs entirely on the inspector (Whisper on the daemon) — never on-device.
     * Requires an active connection. Throws on error/timeout.
     */
    suspend fun transcribeVoice(audioPath: String): String {
        val plugin = snapbug?.getPlugin(SnapbugDebugFeedbackPlugin::class)
            ?: throw IllegalStateException("SDK not initialized or DebugFeedback plugin not installed")
        check(isConnected()) { "Snapbug is not connected" }
        val requestId = "voice-req-${io.snapbug.recorder.currentTimeMillis()}"
        return plugin.requestVoiceTranscript(audioPath, requestId)
    }

    fun isConnected(): Boolean {
        return snapbug?.connectionState?.value is SnapbugConnectionState.Connected
    }
}
