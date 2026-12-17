@file:OptIn(SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A chat/run response or event from the desktop, as received (`method` from
 * `Protocol.ToDevice.DebugFeedback`, `body` as JSON); debug-feedback parses it.
 * [CONNECTED] is synthetic: the SDK (re)connected, so state should be requested again.
 */
data class FlowEvent(
    val method: String,
    val body: String,
) {
    companion object {
        const val CONNECTED = "connected"
    }
}

data class BuildData(
    val id: String,
    val title: String,
    val timestamp: String,
    val branch: String,
    val status: String,
    val preview: String,
)

data class BuildDetailData(
    val id: String,
    val title: String,
    val timestamp: String,
    val branch: String,
    val status: String,
    val changelog: String? = null,
    val artifactUrl: String? = null,
    val commitHash: String? = null,
    val duration: String? = null,
)

/** Twin of `PackageResponse` from `:snapbug`: the desktop's reply to a `.snapbug` package transfer. */
sealed interface PackageResponse {
    val reportId: String
    val transferId: String
    data class Accept(
        override val reportId: String,
        override val transferId: String,
        val offset: Long,
    ) : PackageResponse
    data class Ack(
        override val reportId: String,
        override val transferId: String,
        val taskId: String,
    ) : PackageResponse
    data class Reject(
        override val reportId: String,
        override val transferId: String,
        val reason: String,
        val restart: Boolean,
    ) : PackageResponse
}

interface SnapbugDebugFeedbackPlugin : SnapbugPlugin {
    fun sendFile(localFilePath: String, remotePath: String, taskId: String)
    /** Chat and run requests to the desktop (methods from `Protocol.FromDevice.DebugFeedback`). */
    fun sendFlow(method: String, bodyJson: String)
    /** Responses and events from the desktop; [FlowEvent.CONNECTED] after every connect. */
    val flowEvents: Flow<FlowEvent>
    fun requestPolicy()
    val policyUpdates: Flow<String>
    val builds: StateFlow<List<BuildData>?>
    val selectedBuild: StateFlow<BuildDetailData?>
    fun requestBuilds()
    fun requestBuildDetail(id: String)
    fun requestBuildApk(id: String)
    fun clearSelectedBuild()
    @SnapbugMarker
    val packageResponses: SharedFlow<PackageResponse>
    @SnapbugMarker
    suspend fun sendPackageOffer(reportId: String, transferId: String, size: Long, sha256: String)
    @SnapbugMarker
    suspend fun sendPackageEnd(reportId: String, transferId: String)
    /** [frame] is already tagged SBP1. false: the channel didn't take it (no connection/full). */
    @SnapbugMarker
    suspend fun sendPackageFrame(frame: ByteArray): Boolean
    /** Generation of the active transport; the no-op has no transport, so always 0. */
    @SnapbugMarker
    fun packageTransportEpoch(): Long
}

object DebugFeedbackFiles {
    const val SCREENSHOT = "screenshot.jpg"
    const val AUDIO = "audio.m4a"
    const val VIDEO = "video.mp4"

    fun screenshotFileName(index: Int): String =
        if (index == 0) SCREENSHOT else "screenshot_$index.jpg"
}

class SnapbugDebugFeedbackConfig : SnapbugPluginConfig

object SnapbugDebugFeedback :
    SnapbugPluginFactory<SnapbugDebugFeedbackConfig, SnapbugDebugFeedbackPlugin> {
    override val name: String = "DebugFeedback"
    override val pluginId: String = Protocol.ToDevice.DebugFeedback.Plugin

    override fun createConfig(context: SnapbugContext) = SnapbugDebugFeedbackConfig()

    override fun install(
        pluginConfig: SnapbugDebugFeedbackConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugDebugFeedbackPlugin = SnapbugDebugFeedbackPluginNoOp
}

private object SnapbugDebugFeedbackPluginNoOp : SnapbugDebugFeedbackPlugin {
    override val key: String = Protocol.FromDevice.DebugFeedback.Plugin

    private val _policyUpdates = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private val _builds = MutableStateFlow<List<BuildData>?>(null)
    private val _selectedBuild = MutableStateFlow<BuildDetailData?>(null)

    override val policyUpdates: Flow<String> = _policyUpdates.asSharedFlow()
    override val builds: StateFlow<List<BuildData>?> = _builds.asStateFlow()
    override val selectedBuild: StateFlow<BuildDetailData?> = _selectedBuild.asStateFlow()
    override val packageResponses: SharedFlow<PackageResponse> = MutableSharedFlow<PackageResponse>().asSharedFlow()

    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
    override fun sendFile(localFilePath: String, remotePath: String, taskId: String) = Unit
    override fun sendFlow(method: String, bodyJson: String) = Unit
    override val flowEvents: Flow<FlowEvent> = MutableSharedFlow<FlowEvent>().asSharedFlow()
    override fun requestPolicy() = Unit
    override fun requestBuilds() = Unit
    override fun requestBuildDetail(id: String) = Unit
    override fun requestBuildApk(id: String) = Unit
    override suspend fun sendPackageOffer(reportId: String, transferId: String, size: Long, sha256: String) = Unit
    override suspend fun sendPackageEnd(reportId: String, transferId: String) = Unit
    override suspend fun sendPackageFrame(frame: ByteArray): Boolean = false
    override fun packageTransportEpoch(): Long = 0L
    override fun clearSelectedBuild() {
        _selectedBuild.value = null
    }
}
