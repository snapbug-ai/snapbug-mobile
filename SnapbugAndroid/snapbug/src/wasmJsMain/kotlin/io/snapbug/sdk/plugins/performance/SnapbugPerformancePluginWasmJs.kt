package io.snapbug.sdk.plugins.performance

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugPlugin

// Browser tabs have no comparable FPS/memory/CPU story — metrics collection is a no-op.
internal actual fun createPerformancePlugin(config: SnapbugConfig): SnapbugPlugin {
    return object : SnapbugPlugin {
        override val key: String = Protocol.FromDevice.Performance.Plugin
        override suspend fun onMessageReceived(method: String, body: String) = Unit
        override suspend fun onConnectedToServer() = Unit
    }
}
