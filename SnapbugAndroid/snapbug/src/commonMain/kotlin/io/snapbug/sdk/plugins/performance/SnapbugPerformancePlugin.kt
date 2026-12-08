package io.snapbug.sdk.plugins.performance

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugPerformanceConfig : SnapbugPluginConfig

/**
 * Runtime performance metrics plugin (FPS / memory / CPU), streamed once per
 * second as `performance/metrics` while connected to the inspector.
 */
object SnapbugPerformance : SnapbugPluginFactory<SnapbugPerformanceConfig, SnapbugPlugin> {
    override val name: String = "Performance"
    override val pluginId: String = Protocol.FromDevice.Performance.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugPerformanceConfig()
    override fun install(
        pluginConfig: SnapbugPerformanceConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPlugin = createPerformancePlugin(snapbugConfig)
}

/**
 * Platform-specific factory — Android (Choreographer + /proc/stat) and iOS
 * (CADisplayLink + mach task info) collect real metrics, wasmJs is a no-op.
 */
internal expect fun createPerformancePlugin(config: SnapbugConfig): SnapbugPlugin
