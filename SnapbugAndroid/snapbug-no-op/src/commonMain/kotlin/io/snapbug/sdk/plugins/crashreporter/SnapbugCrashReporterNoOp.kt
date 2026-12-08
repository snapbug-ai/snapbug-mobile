package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory

class SnapbugCrashReporterConfig : SnapbugPluginConfig {
    var catchFatalErrors: Boolean = true
}

interface SnapbugCrashReporterPlugin : SnapbugPlugin {
    fun setupCrashHandler()
}

object SnapbugCrashReporter :
    SnapbugPluginFactory<SnapbugCrashReporterConfig, SnapbugCrashReporterPlugin> {
    override val name: String = "CrashReporter"
    override val pluginId: String = "CrashReporter"
    override fun createConfig(context: SnapbugContext) = SnapbugCrashReporterConfig()
    override fun install(
        pluginConfig: SnapbugCrashReporterConfig,
        snapbugConfig: SnapbugConfig,
    ): SnapbugCrashReporterPlugin = SnapbugCrashReporterNoOpImpl
}

private object SnapbugCrashReporterNoOpImpl : SnapbugPlugin, SnapbugCrashReporterPlugin {
    override val key: String = "CRASH_REPORTER"
    override suspend fun onMessageReceived(method: String, body: String) = Unit
    override suspend fun onConnectedToServer() = Unit
    override fun setupCrashHandler() = Unit
}
