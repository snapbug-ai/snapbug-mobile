package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.crashreporter.model.CrashReportDataModel
import io.snapbug.sdk.plugins.crashreporter.model.crashReportsListToJson
import io.snapbug.sdk.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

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
        snapbugConfig: SnapbugConfig
    ): SnapbugCrashReporterPlugin {
        val client = snapbugConfig.client as SnapbugMessageSender
        val plugin = SnapbugCrashReporterPluginImpl(
            context = snapbugConfig.context,
            sender = client,
            coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        )
        if (pluginConfig.catchFatalErrors) {
            plugin.setupCrashHandler()
        }
        return plugin
    }
}

internal class SnapbugCrashReporterPluginImpl(
    private val context: SnapbugContext,
    private var sender: SnapbugMessageSender,
    private val coroutineScope: CoroutineScope,
    private val dataSource: SnapbugCrashReporterDataSource = buildSnapbugCrashReporterDataSource(context),
) : SnapbugPlugin, SnapbugCrashReporterPlugin {
    override val key: String = "CRASH_REPORTER"

    override fun setupCrashHandler() {
        val environment = runCatching { crashEnvironment(context) }.getOrDefault(CrashEnvironment())
        CrashHandlerInstallation.install(
            installPlatformHandler = { onCrash -> setupUncaughtExceptionHandler(context, onCrash) },
        ) { info ->
            dataSource.saveCrash(createCrashReport(info, environment))
        }
    }

    override suspend fun onConnectedToServer() {
        coroutineScope.launch {
            try {
                val pendingCrashes = dataSource.loadPendingCrashes()
                if (pendingCrashes.isEmpty()) return@launch
                // sendImmediate throws when it cannot deliver instead of parking the message in
                // the in-memory offline queue, so a crash leaves the disk only once it was sent.
                sender.sendImmediate(
                    plugin = Protocol.FromDevice.CrashReporter.Plugin,
                    method = Protocol.FromDevice.CrashReporter.Method.ReportCrash,
                    body = crashReportsListToJson(pendingCrashes),
                )
                pendingCrashes.forEach { dataSource.deleteCrash(it.crashId) }
            } catch (t: Throwable) {
                SnapbugLogger.logError("Error sending pending crashes, keeping them for the next connection", t)
            }
        }
    }

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // Write-only plugin: the inspector sends nothing for crashes
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun createCrashReport(info: CrashInfo, environment: CrashEnvironment): CrashReportDataModel {
        return CrashReportDataModel(
            crashId = Uuid.random().toString(),
            timestamp = currentTimeMillis(),
            exceptionType = info.type,
            exceptionMessage = info.message,
            stackTrace = info.stackTrace,
            threadName = info.threadName,
            appVersion = environment.appVersion,
            deviceModel = environment.deviceModel,
            osVersion = environment.osVersion,
            screen = info.screen,
        )
    }
}
