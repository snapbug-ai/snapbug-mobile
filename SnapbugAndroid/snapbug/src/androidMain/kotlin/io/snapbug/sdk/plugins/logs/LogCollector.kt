package io.snapbug.sdk.plugins.logs

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Captures logcat output for the current process and sends each line
 * as a plugin message to the Snapbug Desktop / Chrome Extension.
 */
internal class LogCollector(
    private val sender: SnapbugMessageSender,
    private val coroutineScope: CoroutineScope,
    private val ringBuffer: LogRingBuffer,
) {

    private var collectJob: Job? = null
    private val pid = android.os.Process.myPid()
    private val json = Json { encodeDefaults = true }

    // Regex to parse logcat -v threadtime format:
    // "05-07 13:45:01.234  1234  5678 D TagName : message text"
    private val logcatRegex = Regex(
        """^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+\s+(\d+)\s+\d+\s+([VDIWEF])\s+(.+?)\s*:\s(.*)$"""
    )

    fun start() {
        if (collectJob?.isActive == true) return
        collectJob = coroutineScope.launch(Dispatchers.IO) {
            try {
                collectLogcat()
            } catch (t: Throwable) {
                SnapbugLogger.logError("LogCollector error", t)
            }
        }
    }

    fun stop() {
        collectJob?.cancel()
        collectJob = null
    }

    private suspend fun collectLogcat() = withContext(Dispatchers.IO) {
        // Clear existing buffer and start fresh
        Runtime.getRuntime().exec(arrayOf("logcat", "-c")).waitFor()

        val process = Runtime.getRuntime().exec(
            arrayOf("logcat", "-v", "threadtime")
        )

        process.inputStream.bufferedReader().use { reader ->
            while (isActive) {
                val line = reader.readLine() ?: break
                parseLine(line)?.let { entry ->
                    ringBuffer.add(formatEntry(entry))
                    sendEntry(entry)
                }
            }
        }

        process.destroy()
    }

    private fun formatEntry(entry: LogEntryData): String = "${entry.level}/${entry.tag}: ${entry.message}"

    private fun parseLine(line: String): LogEntryData? {
        val match = logcatRegex.matchEntire(line) ?: return null
        val linePid = match.groupValues[1].toIntOrNull() ?: return null

        // Filter to current process only
        if (linePid != pid) return null
        val tag = match.groupValues[3].trim()
        // Диагностика самого SDK пишется на каждую отправку: переслать её — значит породить
        // новую отправку и новую строку, петля в тысячи сообщений в секунду.
        if (tag == SnapbugLogger.TAG) return null

        return LogEntryData(
            level = match.groupValues[2],
            tag = tag,
            message = match.groupValues[4],
            timestamp = currentTimeMillis(),
            pid = linePid,
        )
    }

    private fun sendEntry(entry: LogEntryData) {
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
