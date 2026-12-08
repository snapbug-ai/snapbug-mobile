@file:OptIn(SnapbugMarker::class, kotlin.io.encoding.ExperimentalEncodingApi::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugBinarySender
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// ── Public API ──────────────────────────────────────────────────────────────

/**
 * Ответ или событие чата/прогонов Flow от демона — как пришло (`method` из
 * `Protocol.ToDevice.DebugFeedback`, `body` — JSON); разбирает его debug-feedback (`mobileMain`).
 * [CONNECTED] — синтетическое: SDK (пере)подключился к демону, состояние стоит запросить заново.
 */
data class FlowEvent(
    val method: String,
    val body: String,
) {
    companion object {
        const val CONNECTED = "connected"
    }
}

/**
 * Result of transcribing a voice note on the inspector (Whisper on the daemon).
 * Recognition never runs on-device — the SDK only records + uploads + waits.
 */
data class VoiceTranscript(
    val requestId: String,
    val text: String?,
    val error: String?,
)

interface SnapbugDebugFeedbackPlugin : SnapbugPlugin {
    fun sendFile(localFilePath: String, remotePath: String, taskId: String)
    suspend fun sendFileAwait(localFilePath: String, remotePath: String, taskId: String)
    /** Чат и прогоны Flow: запрос к демону (методы чата, прогонов и менеджера из `Protocol.FromDevice.DebugFeedback`). */
    fun sendFlow(method: String, bodyJson: String)
    /** Ответы и события Flow от демона; после каждого подключения — [FlowEvent.CONNECTED]. */
    val flowEvents: Flow<FlowEvent>

    /** Raw transcription results as they arrive from the inspector, keyed by requestId. */
    val transcriptResults: Flow<VoiceTranscript>

    /**
     * Uploads a recorded voice note to the inspector and suspends until it comes back
     * transcribed (Whisper on the daemon). Returns the recognized text, or throws on
     * error/timeout. [requestId] must be unique per call and is used to correlate the
     * upload with its result. All recognition happens on the inspector — never on-device.
     */
    suspend fun requestVoiceTranscript(audioPath: String, requestId: String): String

    /** Fire-and-forget request for the current report-data-consent policy (sent on connect). */
    fun requestPolicy()

    /**
     * Raw `ToDevice.debugFeedback.policy` bodies as they arrive. `:snapbug` has
     * no dependency on debug-feedback (`mobileMain`) (the reverse is true), so it cannot
     * decode/cache the policy itself — it just forwards the raw JSON here for a
     * debug-feedback-side (`mobileMain`) subscriber to decode and cache.
     */
    val policyUpdates: Flow<String>

    // Builds
    val builds: StateFlow<List<BuildData>?>
    val selectedBuild: StateFlow<BuildDetailData?>
    fun requestBuilds()
    fun requestBuildDetail(id: String)
    fun requestBuildApk(id: String)
    fun clearSelectedBuild()

    // Tasks
    val tasks: StateFlow<List<TaskSummary>?>
    fun requestTasks()
    val taskDetail: StateFlow<TaskDetail?>
    val taskImages: StateFlow<Map<String, ByteArray>>
    fun requestTaskDetail(taskId: String)
    fun requestTaskImage(taskId: String, kind: String)
    fun clearTaskDetail()
    val installRun: StateFlow<InstallRun?>
    /** Просит демон собрать и поставить фикс [taskId]; к запросу прикладывается описание телефона. */
    fun installTask(taskId: String)
    fun clearInstallRun()

    /**
     * Куски APK фикса (`fixApkData`) — ответы на [requestFixApkChunk]; данные уже раскодированы.
     * Внутренний API установки без adb: [SnapbugMarker] скрывает его только от Kotlin.
     */
    @SnapbugMarker
    val fixApkChunks: SharedFlow<FixApkChunk>

    /** `fixApkRead`: кусок APK прогона [runId]. Мимо офлайн-очереди — бросает без транспорта. */
    @SnapbugMarker
    suspend fun requestFixApkChunk(runId: String, offset: Long, length: Int)

    // Пакет `.snapbug` одним файлом.
    //
    // Протокол передачи пакета — внутреннее дело SDK: им пользуется только очередь отчётов
    // модуля debug-feedback (`ProtocolPackageTransport`). Приложение отправляет отчёт через
    // `SnapbugReports.submit`, поэтому члены ниже закрыты [SnapbugMarker] и требуют opt-in.
    // Закрыты они только для Kotlin: opt-in проверяет компилятор Kotlin, а в заголовке
    // фреймворка для Swift/ObjC эти члены видны и вызываются без всякого opt-in.

    /**
     * Ответы десктопа на передачу пакета: `packageAccept` / `packageAck` / `packageReject`.
     * Каждый несёт `reportId` и `transferId` попытки, к которой относится.
     * Внутренний API: [SnapbugMarker] скрывает его только от Kotlin, из Swift/ObjC он виден.
     */
    @SnapbugMarker
    val packageResponses: SharedFlow<PackageResponse>

    /**
     * Предлагает десктопу пакет. [transferId] — идентификатор этой попытки передачи
     * (`[A-Za-z0-9_-]{8,64}`), новый на каждую попытку; десктоп повторяет его во всех ответах.
     * Уходит мимо офлайн-очереди: оффер, доставленный после переподключения, начал бы
     * передачу, которую уже никто не ждёт. Бросает, если транспорт сейчас недоступен.
     * Внутренний API: [SnapbugMarker] скрывает его только от Kotlin, из Swift/ObjC он виден.
     */
    @SnapbugMarker
    suspend fun sendPackageOffer(reportId: String, transferId: String, size: Long, sha256: String)

    /**
     * Сообщает, что все чанки попытки [transferId] отправлены. Мимо офлайн-очереди, как и оффер.
     * Внутренний API: [SnapbugMarker] скрывает его только от Kotlin, из Swift/ObjC он виден.
     */
    @SnapbugMarker
    suspend fun sendPackageEnd(reportId: String, transferId: String)

    /**
     * [frame] уже с меткой SBP1. false — канал не принял кадр (нет соединения/переполнен).
     * Внутренний API: [SnapbugMarker] скрывает его только от Kotlin, из Swift/ObjC он виден.
     */
    @SnapbugMarker
    suspend fun sendPackageFrame(frame: ByteArray): Boolean

    /**
     * Поколение активного транспорта: меняется при каждой смене канала (DataChannel ↔ WebSocket,
     * переподключение). Передача, заставшая смену, прерывается и продолжается следующей попыткой.
     * Внутренний API: [SnapbugMarker] скрывает его только от Kotlin, из Swift/ObjC он виден.
     */
    @SnapbugMarker
    fun packageTransportEpoch(): Long
}

/** Marker prefix + timeout for voice-note uploads transcribed on the inspector. */
private const val VOICE_FILE_PREFIX = "voice-"
private const val VOICE_TRANSCRIBE_TIMEOUT_MS = 180_000L

object DebugFeedbackFiles {
    const val SCREENSHOT = "screenshot.jpg"
    const val AUDIO = "audio.m4a"
    const val VIDEO = "video.mp4"
    const val ANALYTICS = "analytics.json"
    const val LOGS = "logs.txt"
    const val NETWORK = "network.json"
    const val PREFS = "prefs.json"

    fun screenshotFileName(index: Int): String =
        if (index == 0) SCREENSHOT else "screenshot_$index.jpg"
}

class SnapbugDebugFeedbackConfig : SnapbugPluginConfig

// ── Factory ─────────────────────────────────────────────────────────────────

object SnapbugDebugFeedback :
    SnapbugPluginFactory<SnapbugDebugFeedbackConfig, SnapbugDebugFeedbackPlugin> {
    override val name: String = "DebugFeedback"
    override val pluginId: String = Protocol.ToDevice.DebugFeedback.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugDebugFeedbackConfig()

    override fun install(
        pluginConfig: SnapbugDebugFeedbackConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugDebugFeedbackPlugin {
        // A debug-feedback SDK must NEVER crash the host app. The handler is the
        // last-resort net for any fire-and-forget launch on this scope (e.g. a
        // network send throwing when the daemon is unreachable).
        val crashSafeHandler = CoroutineExceptionHandler { _, t ->
            SnapbugLogger.logError("DebugFeedback: uncaught coroutine error", t)
        }
        return SnapbugDebugFeedbackPluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender,
            fileSender = snapbugConfig.client as SnapbugFileSender,
            binarySender = snapbugConfig.client as SnapbugBinarySender,
            coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + crashSafeHandler),
        )
    }
}

// ── Expect/actual for file handling ─────────────────────────────────────────

internal expect fun buildDebugFeedbackFileFromPath(path: String): SnapbugFile?

/** Описание телефона для `installTask`; null — платформа не ставит фиксы (iOS, веб). */
internal expect fun installDeviceInfo(): InstallDevice?

// ── Implementation ──────────────────────────────────────────────────────────

@Serializable
private data class TranscribeResultBody(
    val requestId: String,
    val text: String? = null,
    val error: String? = null,
)

@Serializable
private data class PackageAcceptBody(
    val reportId: String,
    val transferId: String,
    val offset: Long,
)

@Serializable
private data class PackageAckBody(
    val reportId: String,
    val transferId: String,
    val taskId: String,
)

@Serializable
private data class PackageRejectBody(
    val reportId: String,
    val transferId: String,
    val reason: String,
    val restart: Boolean,
)

@Serializable
private data class PackageOfferBody(
    val reportId: String,
    val transferId: String,
    val size: Long,
    val sha256: String,
)

@Serializable
private data class PackageEndBody(
    val reportId: String,
    val transferId: String,
)


internal class SnapbugDebugFeedbackPluginImpl(
    private val sender: SnapbugMessageSender,
    private val fileSender: SnapbugFileSender,
    private val binarySender: SnapbugBinarySender,
    private val coroutineScope: CoroutineScope,
    private val deviceInfo: () -> InstallDevice? = ::installDeviceInfo,
) : SnapbugDebugFeedbackPlugin {

    override val key: String = Protocol.FromDevice.DebugFeedback.Plugin

    private val json = Json { ignoreUnknownKeys = true }
    private val _transcriptResults = MutableSharedFlow<VoiceTranscript>(extraBufferCapacity = 8)
    // replay = 1 so a subscriber that attaches after the policy already arrived
    // (e.g. the debug-feedback bridge (`mobileMain`), wired at SDK init) still gets it.
    private val _policyUpdates = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)
    private val _builds = MutableStateFlow<List<BuildData>?>(null)
    private val _selectedBuild = MutableStateFlow<BuildDetailData?>(null)
    private val _tasks = MutableStateFlow<List<TaskSummary>?>(null)
    private val _taskDetail = MutableStateFlow<TaskDetail?>(null)
    private val _taskImages = MutableStateFlow<Map<String, ByteArray>>(emptyMap())
    private val _installRun = MutableStateFlow<InstallRun?>(null)
    private val _packageResponses = MutableSharedFlow<PackageResponse>(extraBufferCapacity = 16)
    // В полёте до 4 кусков; запас — на повторы, ответы которых пришли с опозданием.
    private val _fixApkChunks = MutableSharedFlow<FixApkChunk>(extraBufferCapacity = 16)
    // Стриминг ответа агента — частые дельты; экран может на миг не успевать.
    private val _flowEvents = MutableSharedFlow<FlowEvent>(extraBufferCapacity = 256)

    override val transcriptResults: Flow<VoiceTranscript> = _transcriptResults.asSharedFlow()
    override val policyUpdates: Flow<String> = _policyUpdates.asSharedFlow()
    override val builds: StateFlow<List<BuildData>?> = _builds.asStateFlow()
    override val selectedBuild: StateFlow<BuildDetailData?> = _selectedBuild.asStateFlow()
    override val tasks: StateFlow<List<TaskSummary>?> = _tasks.asStateFlow()
    override val taskDetail: StateFlow<TaskDetail?> = _taskDetail.asStateFlow()
    override val taskImages: StateFlow<Map<String, ByteArray>> = _taskImages.asStateFlow()
    override val installRun: StateFlow<InstallRun?> = _installRun.asStateFlow()
    override val packageResponses: SharedFlow<PackageResponse> = _packageResponses.asSharedFlow()
    override val fixApkChunks: SharedFlow<FixApkChunk> = _fixApkChunks.asSharedFlow()
    override val flowEvents: Flow<FlowEvent> = _flowEvents.asSharedFlow()

    override suspend fun onConnectedToServer() {
        // Best-effort: requestPolicy() is fire-and-forget (queued send on
        // coroutineScope, failures logged internally) and never throws
        // synchronously, so there is nothing here for a caller to catch.
        requestPolicy()
        _flowEvents.tryEmit(FlowEvent(FlowEvent.CONNECTED, "{}"))
    }

    override suspend fun onMessageReceived(method: String, body: String) {
        if (method in FLOW_TO_DEVICE_METHODS) {
            _flowEvents.tryEmit(FlowEvent(method, body))
            return
        }
        when (method) {
            Protocol.ToDevice.DebugFeedback.Method.TranscribeResult -> {
                try {
                    val parsed = json.decodeFromString(TranscribeResultBody.serializer(), body)
                    _transcriptResults.tryEmit(
                        VoiceTranscript(
                            requestId = parsed.requestId,
                            text = parsed.text,
                            error = parsed.error,
                        )
                    )
                } catch (t: Throwable) {
                    SnapbugLogger.logError("DebugFeedback: failed to parse transcribeResult", t)
                }
            }
            Protocol.ToDevice.DebugFeedback.Method.BuildsResponse -> {
                try {
                    val parsed = json.decodeFromString(BuildsResponseBody.serializer(), body)
                    _builds.value = parsed.builds
                } catch (t: Throwable) {
                    SnapbugLogger.logError("DebugFeedback: failed to parse buildsResponse", t)
                }
            }
            Protocol.ToDevice.DebugFeedback.Method.BuildDetailResponse -> {
                try {
                    val parsed = json.decodeFromString(BuildDetailData.serializer(), body)
                    _selectedBuild.value = parsed
                } catch (t: Throwable) {
                    SnapbugLogger.logError("DebugFeedback: failed to parse buildDetailResponse", t)
                }
            }
            Protocol.ToDevice.DebugFeedback.Method.TaskList -> {
                try {
                    _tasks.value = json.decodeFromString(TaskListBody.serializer(), body).tasks
                } catch (t: Throwable) {
                    SnapbugLogger.logError("DebugFeedback: failed to parse taskList", t)
                }
            }
            Protocol.ToDevice.DebugFeedback.Method.TaskStatusUpdate -> {
                try {
                    val u = json.decodeFromString(TaskStatusUpdateBody.serializer(), body)
                    _tasks.value = _tasks.value?.map {
                        if (it.id == u.taskId) it.copy(status = u.status) else it
                    }
                } catch (t: Throwable) {
                    SnapbugLogger.logError("DebugFeedback: failed to parse taskStatusUpdate", t)
                }
            }
            Protocol.ToDevice.DebugFeedback.Method.TaskDetailResponse -> {
                try { _taskDetail.value = json.decodeFromString(TaskDetail.serializer(), body) }
                catch (t: Throwable) { SnapbugLogger.logError("DebugFeedback: failed to parse taskDetailResponse", t) }
            }
            Protocol.ToDevice.DebugFeedback.Method.TaskImageResponse -> {
                try {
                    val r = json.decodeFromString(TaskImageResponseBody.serializer(), body)
                    val b64 = r.base64
                    if (b64 != null) {
                        val bytes = kotlin.io.encoding.Base64.decode(b64)
                        _taskImages.value = _taskImages.value + ("${r.taskId}:${r.kind}" to bytes)
                    }
                } catch (t: Throwable) { SnapbugLogger.logError("DebugFeedback: failed to parse taskImageResponse", t) }
            }
            Protocol.ToDevice.DebugFeedback.Method.InstallProgress -> {
                try { _installRun.value = json.decodeFromString(InstallRun.serializer(), body) }
                catch (t: Throwable) { SnapbugLogger.logError("DebugFeedback: failed to parse installProgress", t) }
            }
            Protocol.ToDevice.DebugFeedback.Method.FixApkData -> {
                runCatching { json.decodeFromString(FixApkDataBody.serializer(), body) }
                    .onSuccess { b ->
                        val bytes = b.data?.let { runCatching { kotlin.io.encoding.Base64.decode(it) }.getOrNull() }
                        val error = b.error ?: if (bytes == null) "fixApkData without data" else null
                        _fixApkChunks.tryEmit(FixApkChunk(b.runId, b.offset, bytes.takeIf { error == null }, error))
                    }
                    .onFailure { SnapbugLogger.logError("DebugFeedback: failed to parse fixApkData", it) }
            }
            Protocol.ToDevice.DebugFeedback.Method.Policy -> {
                // Decoding/caching happens in debug-feedback (`mobileMain`) (ConsentPolicyReceiver),
                // which this module cannot depend on — forward the raw body instead.
                _policyUpdates.tryEmit(body)
            }
            Protocol.ToDevice.DebugFeedback.Method.PackageAccept -> {
                runCatching { json.decodeFromString(PackageAcceptBody.serializer(), body) }
                    .onSuccess { _packageResponses.tryEmit(PackageResponse.Accept(it.reportId, it.transferId, it.offset)) }
                    .onFailure { SnapbugLogger.logError("DebugFeedback: failed to parse packageAccept", it) }
            }
            Protocol.ToDevice.DebugFeedback.Method.PackageAck -> {
                runCatching { json.decodeFromString(PackageAckBody.serializer(), body) }
                    .onSuccess { _packageResponses.tryEmit(PackageResponse.Ack(it.reportId, it.transferId, it.taskId)) }
                    .onFailure { SnapbugLogger.logError("DebugFeedback: failed to parse packageAck", it) }
            }
            Protocol.ToDevice.DebugFeedback.Method.PackageReject -> {
                runCatching { json.decodeFromString(PackageRejectBody.serializer(), body) }
                    .onSuccess {
                        _packageResponses.tryEmit(PackageResponse.Reject(it.reportId, it.transferId, it.reason, it.restart))
                    }
                    .onFailure { SnapbugLogger.logError("DebugFeedback: failed to parse packageReject", it) }
            }
        }
    }

    override suspend fun sendPackageOffer(reportId: String, transferId: String, size: Long, sha256: String) {
        // sendImmediate, а не send: оффер из офлайн-очереди, приехавший после
        // переподключения, начал бы передачу без отправителя, который ждёт ответа.
        sender.sendImmediate(
            plugin = Protocol.FromDevice.DebugFeedback.Plugin,
            method = Protocol.FromDevice.DebugFeedback.Method.PackageOffer,
            body = json.encodeToString(PackageOfferBody.serializer(), PackageOfferBody(reportId, transferId, size, sha256)),
        )
    }

    override suspend fun sendPackageEnd(reportId: String, transferId: String) {
        sender.sendImmediate(
            plugin = Protocol.FromDevice.DebugFeedback.Plugin,
            method = Protocol.FromDevice.DebugFeedback.Method.PackageEnd,
            body = json.encodeToString(PackageEndBody.serializer(), PackageEndBody(reportId, transferId)),
        )
    }

    override suspend fun sendPackageFrame(frame: ByteArray): Boolean =
        binarySender.sendBinaryFrame(frame)

    override fun packageTransportEpoch(): Long = binarySender.transportEpoch()

    override fun requestBuilds() {
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestBuilds,
            "{}",
        )
    }

    override fun requestBuildDetail(id: String) {
        _selectedBuild.value = null
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestBuildDetail,
            json.encodeToString(BuildDetailRequestBody(id)),
        )
    }

    override fun requestBuildApk(id: String) {
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestBuildApk,
            json.encodeToString(BuildDetailRequestBody(id)),
        )
    }

    override fun clearSelectedBuild() {
        _selectedBuild.value = null
    }

    override fun sendFlow(method: String, bodyJson: String) {
        safeSend(Protocol.FromDevice.DebugFeedback.Plugin, method, bodyJson)
    }

    override fun requestTasks() {
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.ListTasks,
            "{}",
        )
    }

    override fun requestTaskDetail(taskId: String) {
        _taskDetail.value = null
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestTaskDetail,
            json.encodeToString(TaskDetailRequestBody(taskId)),
        )
    }

    override fun requestTaskImage(taskId: String, kind: String) {
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestTaskImage,
            json.encodeToString(TaskImageRequestBody(taskId, kind)),
        )
    }

    override fun clearTaskDetail() { _taskDetail.value = null }

    override fun installTask(taskId: String) {
        _installRun.value = null
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.InstallTask,
            json.encodeToString(InstallTaskRequestBody(taskId, deviceInfo())),
        )
    }

    override fun clearInstallRun() { _installRun.value = null }

    override suspend fun requestFixApkChunk(runId: String, offset: Long, length: Int) {
        // sendImmediate: запрос куска из офлайн-очереди после переподключения никто бы уже не ждал.
        sender.sendImmediate(
            plugin = Protocol.FromDevice.DebugFeedback.Plugin,
            method = Protocol.FromDevice.DebugFeedback.Method.FixApkRead,
            body = json.encodeToString(FixApkReadBody.serializer(), FixApkReadBody(runId, offset, length)),
        )
    }

    override fun requestPolicy() {
        // Fire-and-forget, queued like requestBuilds: idempotent
        // and stateless, so a late/queued replay is fine (unlike package offers,
        // which require sendImmediate — see sendPackageOffer). Failures are
        // logged via safeSendAwait and never propagate to onConnectedToServer's
        // caller.
        safeSend(
            Protocol.FromDevice.DebugFeedback.Plugin,
            Protocol.FromDevice.DebugFeedback.Method.RequestPolicy,
            "{}",
        )
    }

    override fun sendFile(localFilePath: String, remotePath: String, taskId: String) {
        coroutineScope.launch {
            // Fire-and-forget: contain failures (e.g. transport down → ConnectException)
            // so they never crash the host app. Mirrors safeSendAwait for messages.
            try {
                sendFileAwait(localFilePath, remotePath, taskId)
            } catch (t: Throwable) {
                SnapbugLogger.logError("DebugFeedback sendFile error", t)
            }
        }
    }

    override suspend fun sendFileAwait(localFilePath: String, remotePath: String, taskId: String) {
        val file = buildDebugFeedbackFileFromPath(localFilePath)
        if (file == null) {
            throw IllegalStateException("DebugFeedback: sendFile not supported on this platform ($localFilePath)")
        }
        fileSender.send(file = file, infos = SnapbugFileInfo(path = remotePath, requestId = taskId))
    }

    override suspend fun requestVoiceTranscript(audioPath: String, requestId: String): String =
        coroutineScope {
            // Subscribe BEFORE uploading so we never miss the result. The upload itself is the
            // trigger on the inspector — it recognises `voice-<requestId>.m4a` and replies with
            // a transcribeResult carrying the same requestId. Recognition runs on the daemon only.
            val awaiting = async {
                withTimeoutOrNull(VOICE_TRANSCRIBE_TIMEOUT_MS) {
                    _transcriptResults.first { it.requestId == requestId }
                }
            }
            sendFileAwait(audioPath, "$VOICE_FILE_PREFIX$requestId.m4a", requestId)
            val result = awaiting.await()
                ?: throw IllegalStateException("Transcription timed out")
            result.error?.let { throw IllegalStateException(it) }
            result.text.orEmpty()
        }

    private fun safeSend(plugin: String, method: String, body: String) {
        coroutineScope.launch {
            safeSendAwait(plugin, method, body)
        }
    }

    private suspend fun safeSendAwait(plugin: String, method: String, body: String) {
        try {
            sender.send(plugin = plugin, method = method, body = body)
        } catch (t: Throwable) {
            SnapbugLogger.logError("DebugFeedback send error", t)
        }
    }
}

private val FLOW_TO_DEVICE_METHODS: Set<String> = with(Protocol.ToDevice.DebugFeedback.Method) {
    setOf(FlowResult, ChatListResponse, ChatSnapshot, ChatMessage, RunSnapshot, RunUpdate, ManagerUpdate)
}
