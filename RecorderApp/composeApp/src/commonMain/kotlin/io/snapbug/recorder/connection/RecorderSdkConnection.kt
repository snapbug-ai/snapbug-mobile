package io.snapbug.recorder.connection

import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.toAnnotation
import io.snapbug.recorder.platform.platformProjectCacheStore
import io.snapbug.recorder.report.ProjectCache
import io.snapbug.reportpackage.AppInfo
import io.snapbug.sdk.debugfeedback.SnapbugReports
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionError
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Adapter that wraps the Snapbug SDK for RecorderApp: connection management and bug report
 * sending are delegated to the SDK (reports go through [SnapbugReports]).
 */
class RecorderSdkConnection(
    private val context: SnapbugContext,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<DesktopConnectionState>(DesktopConnectionState.Disconnected)
    private var stateCollectionJob: Job? = null

    /** Set by a refused room code, cleared once a code connects or the user tries another. */
    private var roomNotFound = false

    /** True once a pairing was tried (code submitted, or a saved room was used); until then SDK errors are not shown. */
    private var attempted = false

    private val snapbug: Snapbug? get() = try { Snapbug.instance } catch (_: Throwable) { null }

    val state: StateFlow<DesktopConnectionState> = _state

    private val projectCache = ProjectCache(platformProjectCacheStore(context))

    /** Desktop projects as last received (persisted); empty until a desktop answered once. */
    val projects: StateFlow<List<ProjectRef>> = projectCache.projects

    /** Asks the desktop for its projects; bound to the plugin it was created for. */
    private var flowClient: FlowChatClient? = null
    private var flowClientPlugin: SnapbugDebugFeedbackPlugin? = null
    private var flowClientJob: Job? = null

    /** Whether the SDK reported Connected last time; a change to true refreshes the project list. */
    private var sdkConnected = false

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
                    attempted = true
                    _state.value = _state.value.keepingRoomNotFound(roomNotFound = true)
                }
            }
            sdk.connectionState.collect { sdkState ->
                val mapped = sdkState.toDesktopConnectionState()
                val connected = mapped is DesktopConnectionState.Connected
                if (connected) {
                    roomNotFound = false
                    attempted = true
                    if (!sdkConnected) refreshProjects(sdk)
                }
                sdkConnected = connected
                _state.value = mapped.keepingRoomNotFound(roomNotFound).hidingUnattemptedError(attempted)
            }
        }
    }

    /**
     * Requests the desktop's project list; the reply lands in [projects]. The desktop answers it for
     * the recorder too (it is handled before the per-device project lookup). The plugin's own
     * "connected" event asks again, since the session may only be ready after the state flips.
     */
    private fun refreshProjects(sdk: Snapbug) {
        val plugin = sdk.getPlugin(SnapbugDebugFeedbackPlugin::class) ?: return
        val client = flowClient?.takeIf { flowClientPlugin === plugin } ?: run {
            flowClientJob?.cancel()
            val job = SupervisorJob(scope.coroutineContext[Job])
            val clientScope = CoroutineScope(scope.coroutineContext + job)
            val created = FlowChatClient({ method, body -> plugin.sendFlow(method, body) }, plugin.flowEvents, clientScope)
            clientScope.launch { created.projects.filterNotNull().collect(projectCache::update) }
            clientScope.launch {
                plugin.flowEvents.filter { it.method == FlowEvent.CONNECTED }.collect { created.listProjects() }
            }
            flowClient = created
            flowClientPlugin = plugin
            flowClientJob = job
            created
        }
        // Queued behind the client's own event collector, so the reply cannot outrun it.
        scope.launch { client.listProjects() }
    }

    fun connectWithInfo(info: ConnectionInfo) {
        roomNotFound = false
        attempted = true
        _state.value = DesktopConnectionState.Connecting
        // The project list belongs to the desktop it came from: another room drops it until that
        // desktop answers. A fresh client too, so its reply always reaches the cache even when it
        // equals the old client's last list.
        projectCache.bindRoom(info.roomCode ?: info.host.orEmpty())
        flowClientJob?.cancel()
        flowClient = null
        flowClientPlugin = null
        flowClientJob = null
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

    /**
     * Starts the SDK without a connection if nothing started it yet (iOS has no Application).
     * Idempotent; on Android the Application has already started it. Report saving needs a started SDK.
     */
    fun ensureStarted() {
        if (snapbug != null) return
        try {
            startSnapbug(context) { install(SnapbugDebugFeedback) }
        } catch (e: Throwable) {
            SnapbugLogger.log("RecorderSdkConnection.ensureStarted failed: ${e.message}")
            return
        }
        snapbug?.let { observeSdkState(it) }
    }

    fun disconnect() {
        snapbug?.disconnect()
    }

    /**
     * Saves the report as a `.snapbug` package via the SDK ([SnapbugReports]). No connection needed:
     * the SDK queue sends the package once the desktop is reachable.
     *
     * @param screenshots all images in order; the [annotations] markup belongs to the first one.
     * @param annotations markup of the first image in normalized coordinates, converted to the
     *   [imageWidth]×[imageHeight] image pixels. Without an image size the SDK drops it.
     * @param videoPath the recorded `.mp4` (it also carries the microphone track the inspector
     *   transcribes). The SDK deletes the [videoPath] and [audioPath] files after assembly.
     * @param capturedApp package of the app on screen at capture time; the report is about it.
     * @return the assembly result; [SnapbugReports.Result.Failed.reason] is for logging only.
     */
    suspend fun sendBugReport(
        screenshots: List<ByteArray>,
        description: String? = null,
        audioPath: String? = null,
        annotations: List<AnnotationData> = emptyList(),
        imageWidth: Int = 0,
        imageHeight: Int = 0,
        videoPath: String? = null,
        capturedApp: String? = null,
    ): SnapbugReports.Result {
        SnapbugLogger.log(
            "RecorderSdkConnection.sendBugReport app=$capturedApp connected=${isConnected()} screenshots=${screenshots.size} hasDescription=${!description.isNullOrBlank()} hasAudio=${audioPath != null} hasVideo=${videoPath != null} annotations=${annotations.size}"
        )
        // The picker's choice belongs to the room whose list it came from; a later package delivered
        // to another desktop is guarded by the SDK itself (it records the room the pick was built for).
        SnapbugReports.project = projectCache.stillOffered(SnapbugReports.project)
        val result = SnapbugReports.submit(
            description = description.orEmpty(),
            screenshots = screenshots,
            annotations = annotations.map { it.toAnnotation(imageWidth.toFloat(), imageHeight.toFloat()) },
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            videoPath = videoPath,
            audioPath = audioPath,
            app = capturedApp?.let { AppInfo(packageName = it) },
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
     * Uploads a recorded voice note to the desktop and returns the transcribed text.
     * Recognition runs on the desktop, never on-device. Requires an active connection.
     * Throws on error/timeout.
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
