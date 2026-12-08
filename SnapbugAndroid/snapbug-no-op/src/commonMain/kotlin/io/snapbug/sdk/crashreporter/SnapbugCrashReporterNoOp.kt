package io.snapbug.sdk.crashreporter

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

object SnapbugCrashReporter : SnapbugPluginFactory<SnapbugCrashReporterConfig, SnapbugCrashReporterPlugin> {
    override val name: String = "CrashReporter"
    override val pluginId: String = "CrashReporter"
    override fun createConfig(context: SnapbugContext) = SnapbugCrashReporterConfig()
    override fun install(
        pluginConfig: SnapbugCrashReporterConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugCrashReporterPlugin {
        return SnapbugCrashReporterNoOpImpl()
    }
}

internal class SnapbugCrashReporterNoOpImpl : SnapbugPlugin, SnapbugCrashReporterPlugin {
    override val key: String
        get() = "CRASH_REPORTER"

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        // no op
    }

    override fun setupCrashHandler() {
        // no op
    }
}
