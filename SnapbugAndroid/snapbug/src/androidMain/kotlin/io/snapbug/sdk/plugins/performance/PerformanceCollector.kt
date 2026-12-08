package io.snapbug.sdk.plugins.performance

import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.core.SnapbugMessageSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

internal actual fun createPerformancePlugin(config: SnapbugConfig): SnapbugPlugin {
    return SnapbugPerformancePlugin(
        sender = config.client as SnapbugMessageSender,
    )
}

class SnapbugPerformancePlugin internal constructor(
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin {
    override val key: String = Protocol.FromDevice.Performance.Plugin

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    // FPS tracking via Choreographer
    private var frameCount = 0
    private var lastFpsTimestamp = 0L
    private var currentFps = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val nowMs = frameTimeNanos / 1_000_000
            if (lastFpsTimestamp == 0L) {
                lastFpsTimestamp = nowMs
            }
            frameCount++
            val elapsed = nowMs - lastFpsTimestamp
            if (elapsed >= 1000) {
                currentFps = ((frameCount * 1000L) / elapsed).toInt().coerceAtMost(120)
                frameCount = 0
                lastFpsTimestamp = nowMs
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // CPU tracking
    private var lastCpuTotal = 0L
    private var lastCpuIdle = 0L

    private var collecting = false

    override suspend fun onMessageReceived(method: String, body: String) {
        // No incoming messages to handle for performance plugin
    }

    override suspend fun onConnectedToServer() {
        startCollecting()
    }

    private fun startCollecting() {
        if (collecting) return
        collecting = true

        // Start FPS tracking on main thread
        mainHandler.post {
            lastFpsTimestamp = 0L
            frameCount = 0
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }

        // Start periodic metric sending
        scope.launch {
            // Give FPS counter a moment to initialize
            delay(1500)
            while (isActive) {
                try {
                    val metrics = collectMetrics()
                    sender.send(
                        plugin = Protocol.FromDevice.Performance.Plugin,
                        method = Protocol.FromDevice.Performance.Method.Metrics,
                        body = metrics,
                    )
                } catch (t: Throwable) {
                    SnapbugLogger.logError("Performance metrics error", t)
                }
                delay(1000)
            }
        }
    }

    private fun collectMetrics(): String {
        val runtime = Runtime.getRuntime()
        val totalMemory = runtime.totalMemory()
        val freeMemory = runtime.freeMemory()
        val maxMemory = runtime.maxMemory()
        val usedMemoryMb = ((totalMemory - freeMemory) / (1024 * 1024)).toInt()
        val maxMemoryMb = (maxMemory / (1024 * 1024)).toInt()

        val cpuPercent = readCpuPercent()
        val timestamp = System.currentTimeMillis()

        return buildString {
            append("{\"fps\":")
            append(currentFps)
            append(",\"memoryUsedMb\":")
            append(usedMemoryMb)
            append(",\"memoryMaxMb\":")
            append(maxMemoryMb)
            append(",\"cpuPercent\":")
            append(cpuPercent)
            append(",\"timestamp\":")
            append(timestamp)
            append("}")
        }
    }

    /**
     * Reads CPU usage from /proc/stat.
     * Returns approximate CPU usage percentage (0-100).
     */
    private fun readCpuPercent(): Int {
        return try {
            val statLine = File("/proc/stat").bufferedReader().use { reader ->
                reader.readLine() // first line is aggregate "cpu ..."
            } ?: return 0

            val parts = statLine.split("\\s+".toRegex())
            if (parts.size < 5) return 0

            // cpu user nice system idle iowait irq softirq ...
            val user = parts[1].toLongOrNull() ?: 0
            val nice = parts[2].toLongOrNull() ?: 0
            val system = parts[3].toLongOrNull() ?: 0
            val idle = parts[4].toLongOrNull() ?: 0
            val iowait = if (parts.size > 5) parts[5].toLongOrNull() ?: 0 else 0
            val irq = if (parts.size > 6) parts[6].toLongOrNull() ?: 0 else 0
            val softirq = if (parts.size > 7) parts[7].toLongOrNull() ?: 0 else 0

            val total = user + nice + system + idle + iowait + irq + softirq
            val idleTotal = idle + iowait

            if (lastCpuTotal == 0L) {
                lastCpuTotal = total
                lastCpuIdle = idleTotal
                return 0
            }

            val totalDiff = total - lastCpuTotal
            val idleDiff = idleTotal - lastCpuIdle
            lastCpuTotal = total
            lastCpuIdle = idleTotal

            if (totalDiff == 0L) return 0
            ((totalDiff - idleDiff) * 100 / totalDiff).toInt().coerceIn(0, 100)
        } catch (e: Exception) {
            io.snapbug.sdk.SnapbugLogger.logError("Failed to read CPU usage", e)
            0
        }
    }
}
