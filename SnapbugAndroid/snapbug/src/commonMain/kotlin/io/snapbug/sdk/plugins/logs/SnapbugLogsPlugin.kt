package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugLogsConfig : SnapbugPluginConfig

/**
 * Public surface of the logs plugin. Extends the bare [SnapbugPlugin] with a
 * bounded-history accessor so a consented bug report can attach recent log
 * lines (see `reportFileProducers()` in debug-feedback (`mobileMain`), key `"LOGS"`).
 * Only the Android implementation ([SnapbugLogsPluginImpl] in
 * `SnapbugLogsPluginAndroid.kt`) implements this today — iOS/wasmJs still
 * implement the bare [SnapbugPlugin] (deferred to Plan 4 for iOS os_log).
 */
interface SnapbugLogsPlugin : SnapbugPlugin {
    /** Most recently retained log lines (bounded ring buffer); empty when unavailable. */
    fun recentLines(): List<String>
}

/**
 * Logcat/console logs plugin. Captures logcat output (Android) and streams
 * each line to the Snapbug Desktop / Chrome Extension in real time.
 */
object SnapbugLogs : SnapbugPluginFactory<SnapbugLogsConfig, SnapbugPlugin> {
    override val name: String = "Logs"
    override val pluginId: String = "logs"

    override fun createConfig(context: SnapbugContext) = SnapbugLogsConfig()

    override fun install(
        pluginConfig: SnapbugLogsConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugPlugin = createLogsPlugin(snapbugConfig)
}

/**
 * Platform-specific factory — Android creates a real LogCollector,
 * other platforms return a no-op.
 */
internal expect fun createLogsPlugin(config: SnapbugConfig): SnapbugPlugin
