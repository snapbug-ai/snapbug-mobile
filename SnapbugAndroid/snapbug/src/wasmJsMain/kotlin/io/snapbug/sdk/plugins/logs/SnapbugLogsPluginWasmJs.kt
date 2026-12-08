package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal actual fun createLogsPlugin(config: SnapbugConfig): SnapbugPlugin {
    val sender = config.client as SnapbugMessageSender
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    return SnapbugLogsPluginWasmJs(
        collector = BrowserConsoleCollector(sender = sender, coroutineScope = scope),
    )
}

internal class SnapbugLogsPluginWasmJs(
    private val collector: BrowserConsoleCollector,
) : SnapbugPlugin {

    override val key: String = "logs"

    override suspend fun onConnectedToServer() {
        collector.start()
    }

    override suspend fun onMessageReceived(method: String, body: String) {
        // Write-only plugin — no incoming messages
    }
}

/**
 * Wraps console.log/info/warn/error/debug so every call is forwarded to
 * [callback] as (level, message) while the original console output is kept.
 */
private fun hookConsole(callback: (String, String) -> Unit): Unit = js(
    """{
    ['log', 'info', 'warn', 'error', 'debug'].forEach(function(level) {
        var original = console[level];
        console[level] = function() {
            var parts = [];
            for (var i = 0; i < arguments.length; i++) {
                var a = arguments[i];
                if (typeof a === 'string') { parts.push(a); }
                else { try { parts.push(JSON.stringify(a)); } catch (e) { parts.push(String(a)); } }
            }
            try { callback(level, parts.join(' ')); } catch (e) {}
            return original.apply(console, arguments);
        };
    });
    }"""
)

/**
 * Captures browser console output and streams each call to the Snapbug
 * Desktop / Chrome Extension as a `logs/logEntry` protocol message —
 * the wasmJs counterpart of Android's logcat and iOS's stdout capture.
 */
internal class BrowserConsoleCollector(
    private val sender: SnapbugMessageSender,
    private val coroutineScope: CoroutineScope,
) {

    private var started = false
    private val json = Json { encodeDefaults = true }

    fun start() {
        if (started) return
        started = true
        hookConsole { level, message -> emit(level, message) }
    }

    private fun emit(consoleLevel: String, message: String) {
        // The SDK's own diagnostics (SnapbugLogger prints every WS frame when
        // enabled) must never be re-captured — that would echo forever.
        if (message.contains("SnapbugLogger")) return

        val entry = LogEntryData(
            level = when (consoleLevel) {
                "debug" -> "D"
                "warn" -> "W"
                "error" -> "E"
                else -> "I"
            },
            tag = "console",
            message = message,
            timestamp = currentTimeMillis(),
            pid = 0,
        )
        coroutineScope.launch {
            try {
                sender.send(
                    plugin = Protocol.FromDevice.Logs.Plugin,
                    method = Protocol.FromDevice.Logs.Method.LogEntry,
                    body = json.encodeToString(entry),
                )
            } catch (t: Throwable) {
                // Avoid log spam — silently drop
            }
        }
    }
}
