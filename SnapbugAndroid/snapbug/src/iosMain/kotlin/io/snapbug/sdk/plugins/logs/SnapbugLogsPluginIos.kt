package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.utils.currentTimeMillis
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import platform.posix.STDERR_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix._IONBF
import platform.posix.close
import platform.posix.dup
import platform.posix.dup2
import platform.posix.getpid
import platform.posix.pipe
import platform.posix.read
import platform.posix.setvbuf
import platform.posix.stdout
import platform.posix.write

internal actual fun createLogsPlugin(config: SnapbugConfig): SnapbugPlugin {
    val sender = config.client as SnapbugMessageSender
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    val ringBuffer = LogRingBuffer()
    return SnapbugLogsPluginIosImpl(
        collector = ConsoleLogCollector(sender = sender, coroutineScope = scope, ringBuffer = ringBuffer),
        ringBuffer = ringBuffer,
    )
}

internal class SnapbugLogsPluginIosImpl(
    private val collector: ConsoleLogCollector,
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

/**
 * Captures the process's stdout/stderr (Swift `print`, `NSLog`) by swapping the
 * descriptors for a pipe, tees every byte back to the original console so Xcode
 * output stays intact, and streams complete lines to the Snapbug Desktop /
 * Chrome Extension. `os_log`/`Logger` output bypasses stdio and is not captured.
 */
@OptIn(ExperimentalForeignApi::class)
internal class ConsoleLogCollector(
    private val sender: SnapbugMessageSender,
    private val coroutineScope: CoroutineScope,
    private val ringBuffer: LogRingBuffer,
) {

    private var started = false
    private val json = Json { encodeDefaults = true }
    private val pid = getpid()

    // NSLog prefix: "2026-07-03 14:11:01.123456+0300 SampleApp[123:456] message";
    // the timezone offset is absent on the simulator.
    private val nsLogPrefix = Regex(
        """^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d+(?:[+-]\d{4})?\s+\S+\[\d+:\d+\]\s+"""
    )

    fun start() {
        if (started) return
        started = true
        // stdout is line/block-buffered once it stops being a tty — disable
        // buffering so lines stream in real time instead of in 4K chunks.
        setvbuf(stdout, null, _IONBF, 0u)
        capture(STDOUT_FILENO, level = "I", tag = "stdout")
        capture(STDERR_FILENO, level = "W", tag = "stderr")
    }

    private fun capture(fd: Int, level: String, tag: String) {
        var readFd = -1
        var savedFd = -1
        memScoped {
            val fds = allocArray<IntVar>(2)
            if (pipe(fds) != 0) return
            readFd = fds[0]
            savedFd = dup(fd)
            dup2(fds[1], fd)
            close(fds[1])
        }
        coroutineScope.launch(Dispatchers.IO) {
            readLoop(readFd, savedFd, level, tag)
        }
    }

    private fun readLoop(readFd: Int, savedFd: Int, level: String, tag: String) {
        val buf = ByteArray(4096)
        var pending = ByteArray(0)
        while (true) {
            val n = buf.usePinned { pinned ->
                read(readFd, pinned.addressOf(0), buf.size.convert()).toInt()
            }
            if (n <= 0) break
            buf.usePinned { pinned ->
                write(savedFd, pinned.addressOf(0), n.convert())
            }
            pending += buf.copyOfRange(0, n)
            while (true) {
                val newline = pending.indexOf('\n'.code.toByte())
                if (newline < 0) break
                val line = pending.copyOfRange(0, newline).decodeToString().trimEnd('\r')
                pending = pending.copyOfRange(newline + 1, pending.size)
                if (line.isNotBlank()) emit(line, level, tag)
            }
        }
    }

    private fun emit(rawLine: String, level: String, tag: String) {
        // The SDK's own diagnostics (SnapbugLogger prints every WS frame when
        // enabled) must never be re-captured — that would echo forever.
        if (rawLine.contains("SnapbugLogger")) return

        val message = nsLogPrefix.replace(rawLine, "")
        ringBuffer.add(formatLogLine(level, tag, message))

        val entry = LogEntryData(
            level = level,
            tag = tag,
            message = message,
            timestamp = currentTimeMillis(),
            pid = pid,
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
