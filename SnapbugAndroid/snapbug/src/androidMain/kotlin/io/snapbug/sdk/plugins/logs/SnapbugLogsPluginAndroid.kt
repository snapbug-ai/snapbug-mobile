package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.core.SnapbugMessageSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob

internal actual fun createLogsPlugin(config: SnapbugConfig): SnapbugPlugin {
    val sender = config.client as SnapbugMessageSender
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    val ringBuffer = LogRingBuffer()
    return SnapbugLogsPluginImpl(
        collector = LogCollector(sender = sender, coroutineScope = scope, ringBuffer = ringBuffer),
        ringBuffer = ringBuffer,
    )
}

internal class SnapbugLogsPluginImpl(
    private val collector: LogCollector,
    private val ringBuffer: LogRingBuffer,
) : SnapbugLogsPlugin {

    override val key: String = "logs"

    override suspend fun onConnectedToServer() {
        collector.start()
    }

    override suspend fun onMessageReceived(method: String, body: String) {
        // Write-only plugin — no incoming messages
    }

    override fun recentLines(): List<String> = ringBuffer.snapshot()
}
