package io.snapbug.sdk.crashreporter

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.crashreporter.SnapbugCrashReporter as CoreSnapbugCrashReporter
import io.snapbug.sdk.plugins.crashreporter.SnapbugCrashReporterPlugin as CoreSnapbugCrashReporterPlugin

class SnapbugCrashReporterConfig : SnapbugPluginConfig {
    var catchFatalErrors: Boolean = true
}

/**
 * Snapbug Crash Reporter Plugin.
 */
object SnapbugCrashReporter : SnapbugPluginFactory<SnapbugCrashReporterConfig, SnapbugCrashReporterPlugin> {
    override val name: String = "CrashReporter"
    override val pluginId: String = "CrashReporter"

    override fun createConfig(context: SnapbugContext) = SnapbugCrashReporterConfig()

    override fun install(
        pluginConfig: SnapbugCrashReporterConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugCrashReporterPlugin {
        val corePlugin = CoreSnapbugCrashReporter.install(
            pluginConfig = io.snapbug.sdk.plugins.crashreporter.SnapbugCrashReporterConfig().apply {
                catchFatalErrors = pluginConfig.catchFatalErrors
            },
            snapbugConfig = snapbugConfig,
        )
        // The core install already set up the crash handler when catchFatalErrors is on.
        return SnapbugCrashReporterPluginWrapper(corePlugin)
    }
}

interface SnapbugCrashReporterPlugin : SnapbugPlugin {
    fun setupCrashHandler()
}

private class SnapbugCrashReporterPluginWrapper(
    private val delegate: CoreSnapbugCrashReporterPlugin,
) : SnapbugCrashReporterPlugin {
    override val key: String get() = delegate.key
    override fun setupCrashHandler() = delegate.setupCrashHandler()
    override suspend fun onMessageReceived(method: String, body: String) = delegate.onMessageReceived(method, body)
    override suspend fun onConnectedToServer() = delegate.onConnectedToServer()
}
