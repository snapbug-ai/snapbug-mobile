package io.snapbug.sdk

import io.snapbug.sdk.bridge.SnapbugBridgeConnectionListener
import io.snapbug.sdk.bridge.SnapbugBridgeMessageListener
import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule

/** Mirrors the real artifact; nothing here ever raises anything but [Unknown]. */
enum class SnapbugConnectionError {
    Unknown,
    RoomNotFound,
}

sealed interface SnapbugConnectionState {
    data object Disconnected : SnapbugConnectionState
    data object Connecting : SnapbugConnectionState
    data class Connected(val viaRelay: Boolean) : SnapbugConnectionState
    data class Error(
        val message: String,
        val reason: SnapbugConnectionError = SnapbugConnectionError.Unknown,
    ) : SnapbugConnectionState
}

expect class SnapbugContext

abstract class SnapbugApp {
    companion object {
        var instance: SnapbugApp? = null
            get() = field ?: error("SnapbugApp is not initialized")
            internal set
    }

    interface Client {
        suspend fun connect(onClosed: () -> Unit, onMessageReceived: (message: String) -> Unit)
        suspend fun disconnect()
    }

    open val client: Client? = null
    abstract val isInitialized: StateFlow<Boolean>
    open fun updateServerHost(host: String) {}
}

class Snapbug internal constructor(
    private val plugins: List<SnapbugPlugin>,
) {
    val serverAddress: String = ""
    val connectionState: StateFlow<SnapbugConnectionState> =
        MutableStateFlow(SnapbugConnectionState.Disconnected)

    /** Mirrors the real artifact's one-off connection news; never emits here. */
    val connectionEvents: SharedFlow<SnapbugConnectionError> =
        MutableSharedFlow<SnapbugConnectionError>().asSharedFlow()

    fun sendPluginMessage(plugin: String, method: String, body: String) = Unit

    // Bridge API — mirrors io.snapbug.sdk.Snapbug in the real artifact. The Flutter and
    // React Native wrappers compile against it, so leaving it out of the no-op made
    // their release variant unbuildable and forced them to depend on the real SDK
    // unconditionally, which in turn broke consumers' release builds with duplicate
    // classes.
    fun addBridgeMessageListener(listener: SnapbugBridgeMessageListener) = Unit
    fun removeBridgeMessageListener(listener: SnapbugBridgeMessageListener) = Unit
    fun addBridgeConnectionListener(listener: SnapbugBridgeConnectionListener) = Unit
    fun removeBridgeConnectionListener(listener: SnapbugBridgeConnectionListener) = Unit

    fun disconnect() = Unit
    fun reconnect() = Unit
    fun updateServerHost(host: String) = Unit
    fun updateRelay(relayHost: String?, roomCode: String?, serverHost: String? = null, relayToken: String? = null) = Unit

    fun <T : SnapbugPlugin> getPlugin(pluginClass: kotlin.reflect.KClass<T>): T? =
        plugins.firstOrNull { pluginClass.isInstance(it) } as? T

    companion object {
        var instance: Snapbug? = null
            internal set
    }
}

interface SnapbugPlugin {
    val key: String
    suspend fun onMessageReceived(method: String, body: String)
    suspend fun onConnectedToServer()
}

interface SnapbugPluginConfig

interface SnapbugPluginKey<Config : Any, PluginInstance : Any> {
    val name: String
    val pluginId: String
}

interface SnapbugPluginFactory<Config : SnapbugPluginConfig, PluginInstance : SnapbugPlugin> :
    SnapbugPluginKey<Config, PluginInstance> {
    @SnapbugMarker
    fun createEncoding(): SnapbugEncoding = DefaultEncoding()
    fun createConfig(context: SnapbugContext): Config
    fun install(pluginConfig: Config, snapbugConfig: SnapbugConfig): PluginInstance
}

@SnapbugMarker
interface SnapbugEncoding {
    val serializersModule: SerializersModule
}

@SnapbugMarker
internal class DefaultEncoding : SnapbugEncoding {
    override val serializersModule: SerializersModule = EmptySerializersModule()
}

object SnapbugLogger {
    var enabled: Boolean = false
    fun logError(text: String, throwable: Throwable?) = Unit
    fun log(text: String) = Unit
}

object Protocol {
    object FromDevice {
        object Analytics {
            const val Plugin = "Analytics"
            object Method { const val AddItems = "AddItems" }
        }
        object Dashboard {
            const val Plugin = "Dashboard"
            object Method { const val Update = "update" }
        }
        object Device {
            const val Plugin = "device"
            object Method {
                const val RegisterDevice = "registerDevice"
                const val AppIcon = "appIcon"
            }
        }
        object Database {
            const val Plugin = "database"
            object Method {
                const val Query = "query"
                const val GetDatabases = "getDatabases"
                const val LogQuery = "logQuery"
            }
        }
        object Deeplink {
            const val Plugin = "Deeplink"
            object Method { const val GetDeeplinks = "GetDeeplinks" }
        }
        object Files {
            const val Plugin = "files"
            object Method { const val ListFiles = "listFiles" }
        }
        object Images {
            const val Plugin = "images"
            object Method { const val LogNetworkImage = "logNetworkCall" }
        }
        object Network {
            const val Plugin = "network"
            object Method {
                const val LogNetworkCallRequest = "logNetworkCallRequest"
                const val LogNetworkCallResponse = "logNetworkCallResponse"
                const val LogWebSocketEvent = "logWebSocketEvent"
                const val RegisterWebSocketIds = "registerWebSocketIds"
            }
        }
        object SharedPreferences {
            const val Plugin = "sharedPreferences"
            object Method {
                const val GetSharedPreferences = "getSharedPreferences"
                const val GetSharedPreferenceValue = "getSharedPreferenceValue"
            }
        }
        object Table {
            const val Plugin = "Table"
            object Method { const val AddItems = "AddItems" }
        }
        object CrashReporter {
            const val Plugin = "CrashReporter"
            object Method { const val ReportCrash = "reportCrash" }
        }
        object DebugFeedback {
            const val Plugin = "debugFeedback"
            object Method {
                const val RequestBuilds = "requestBuilds"
                const val RequestBuildDetail = "requestBuildDetail"
                const val RequestBuildApk = "requestBuildApk"
                const val InstallTask = "installTask"
                const val FixApkRead = "fixApkRead"
            }
        }
    }

    object ToDevice {
        object Analytics { const val Plugin = "Analytics" }
        object Dashboard {
            const val Plugin = "Dashboard"
            object Method {
                const val OnClick = "onClick"
                const val OnFormSubmitted = "onFormSubmitted"
                const val OnTextFieldSubmitted = "onTextFieldSubmitted"
                const val OnCheckBoxValueChanged = "onCheckBoxValueChanged"
            }
        }
        object Database {
            const val Plugin = "database"
            object Method {
                const val Query = "query"
                const val GetDatabases = "getDatabases"
            }
        }
        object Device {
            const val Plugin = "device"
            object Method {
                const val GetAppIcon = "getAppIcon"
                const val RestartApp = "restartApp"
            }
        }
        object Files {
            const val Plugin = "files"
            object Method {
                const val ListFiles = "listFiles"
                const val DeleteFile = "deleteFile"
                const val DeleteFiles = "deleteFiles"
                const val DeleteFolderContent = "deleteFolderContent"
                const val GetFile = "getFile"
            }
        }
        object Network {
            const val Plugin = "network"
            object Method {
                const val SetupMocks = "setupMocks"
                const val SetupBadNetworkConfig = "setupBadNetworkConfig"
                const val WebsocketMockMessage = "websocketMockMessage"
            }
        }
        object SharedPreferences {
            const val Plugin = "sharedPreferences"
            object Method {
                const val GetSharedPreferences = "getSharedPreferences"
                const val GetSharedPreferenceValue = "getSharedPreferenceValue"
                const val SetSharedPreferenceValue = "setSharedPreferenceValue"
            }
        }
        object Table {
            const val Plugin = "Table"
            object Method { const val AddItems = "AddItems" }
        }
        object DebugFeedback {
            const val Plugin = "debugFeedback"
            object Method {
                const val BuildsResponse = "buildsResponse"
                const val BuildDetailResponse = "buildDetailResponse"
                const val InstallProgress = "installProgress"
                const val FixApkData = "fixApkData"
            }
        }
    }
}

object ServerHost {
    const val Local = "localhost"
}
