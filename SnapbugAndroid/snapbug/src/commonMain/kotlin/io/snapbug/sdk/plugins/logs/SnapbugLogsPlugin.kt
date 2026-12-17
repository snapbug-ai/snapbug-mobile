package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugLogsConfig : SnapbugPluginConfig

/**
 * Logs plugin with a bounded history, so a bug report can attach recent log lines when the
 * user consents.
 */
interface SnapbugLogsPlugin : SnapbugPlugin {
    /** Most recently retained log lines (bounded ring buffer); empty when unavailable. */
    fun recentLines(): List<String>
}

/**
 * Logs plugin. Captures the platform log output (logcat on Android) and streams each line to
 * the Snapbug inspector in real time.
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

internal expect fun createLogsPlugin(config: SnapbugConfig): SnapbugPlugin
