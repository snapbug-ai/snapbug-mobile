package io.snapbug.sdk.plugins.performance

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.core.SnapbugMessageSender
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSSelectorFromString
import platform.Foundation.timeIntervalSince1970
import platform.QuartzCore.CADisplayLink
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.THREAD_BASIC_INFO
import platform.darwin.TH_FLAGS_IDLE
import platform.darwin.TH_USAGE_SCALE
import platform.darwin.integer_tVar
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_threads
import platform.darwin.task_vm_info_data_t
import platform.darwin.thread_act_array_tVar
import platform.darwin.thread_basic_info_data_t
import platform.darwin.thread_info
import platform.darwin.vm_deallocate
import kotlinx.cinterop.ObjCAction
import platform.darwin.NSObject
import kotlin.concurrent.AtomicInt
import kotlin.math.roundToInt

internal actual fun createPerformancePlugin(config: SnapbugConfig): SnapbugPlugin {
    return SnapbugPerformancePluginIos(
        sender = config.client as SnapbugMessageSender,
    )
}

/**
 * Counts rendered frames via CADisplayLink on the main run loop. Kept as a
 * separate NSObject subclass because CADisplayLink dispatches to an
 * Objective-C selector, which requires an @ObjCAction method on an NSObject.
 */
@OptIn(ExperimentalForeignApi::class)
private class FrameCounter : NSObject() {
    val fps = AtomicInt(0)

    private var frameCount = 0
    private var lastFpsTimestamp = 0.0
    private var displayLink: CADisplayLink? = null

    @ObjCAction
    fun onFrame(link: CADisplayLink) {
        val now = link.timestamp
        if (lastFpsTimestamp == 0.0) {
            lastFpsTimestamp = now
        }
        frameCount++
        val elapsed = now - lastFpsTimestamp
        if (elapsed >= 1.0) {
            fps.value = (frameCount / elapsed).roundToInt().coerceAtMost(120)
            frameCount = 0
            lastFpsTimestamp = now
        }
    }

    fun start() {
        if (displayLink != null) return
        val link = CADisplayLink.displayLinkWithTarget(target = this, selector = NSSelectorFromString("onFrame:"))
        link.addToRunLoop(NSRunLoop.mainRunLoop, forMode = NSRunLoopCommonModes)
        displayLink = link
    }
}

@OptIn(ExperimentalForeignApi::class)
internal class SnapbugPerformancePluginIos(
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin {
    override val key: String = Protocol.FromDevice.Performance.Plugin

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val frameCounter = FrameCounter()
    private var collecting = false

    override suspend fun onMessageReceived(method: String, body: String) {
        // Write-only plugin — no incoming messages
    }

    override suspend fun onConnectedToServer() {
        startCollecting()
    }

    private fun startCollecting() {
        if (collecting) return
        collecting = true

        scope.launch(Dispatchers.Main) { frameCounter.start() }

        scope.launch {
            // Give the FPS counter a moment to initialize
            delay(1500)
            while (isActive) {
                try {
                    sender.send(
                        plugin = Protocol.FromDevice.Performance.Plugin,
                        method = Protocol.FromDevice.Performance.Method.Metrics,
                        body = collectMetrics(),
                    )
                } catch (t: Throwable) {
                    SnapbugLogger.logError("Performance metrics error", t)
                }
                delay(1000)
            }
        }
    }

    private fun collectMetrics(): String {
        val usedMemoryMb = readMemoryFootprintBytes() / (1024 * 1024)
        val maxMemoryMb = (NSProcessInfo.processInfo.physicalMemory / (1024u * 1024u)).toLong()
        val cpuPercent = readCpuPercent()
        val timestamp = (NSDate().timeIntervalSince1970 * 1000).toLong()

        return buildString {
            append("{\"fps\":")
            append(frameCounter.fps.value)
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

    /** Resident footprint of this process (what Xcode's memory gauge shows). */
    private fun readMemoryFootprintBytes(): Long = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<integer_tVar>()).convert()
        val result = task_info(
            mach_task_self_,
            TASK_VM_INFO.convert(),
            info.ptr.reinterpret(),
            count.ptr,
        )
        if (result == KERN_SUCCESS) info.phys_footprint.toLong() else 0L
    }

    /** Sums cpu_usage over this process's threads (0-100). */
    private fun readCpuPercent(): Int = memScoped {
        val threadList = alloc<thread_act_array_tVar>()
        val threadCount = alloc<mach_msg_type_number_tVar>()
        if (task_threads(mach_task_self_, threadList.ptr, threadCount.ptr) != KERN_SUCCESS) {
            return 0
        }
        val threads = threadList.value ?: return 0
        var totalUsage = 0.0
        try {
            for (i in 0 until threadCount.value.toInt()) {
                val info = alloc<thread_basic_info_data_t>()
                val infoCount = alloc<mach_msg_type_number_tVar>()
                infoCount.value = (sizeOf<thread_basic_info_data_t>() / sizeOf<integer_tVar>()).convert()
                val result = thread_info(
                    threads[i],
                    THREAD_BASIC_INFO.convert(),
                    info.ptr.reinterpret(),
                    infoCount.ptr,
                )
                if (result == KERN_SUCCESS && (info.flags and TH_FLAGS_IDLE) == 0) {
                    totalUsage += info.cpu_usage.toDouble() / TH_USAGE_SCALE * 100.0
                }
            }
        } finally {
            vm_deallocate(
                mach_task_self_,
                threads.reinterpret<integer_tVar>().rawValue.toLong().convert(),
                (threadCount.value.toLong() * sizeOf<integer_tVar>()).convert(),
            )
        }
        totalUsage.roundToInt().coerceIn(0, 100)
    }
}
