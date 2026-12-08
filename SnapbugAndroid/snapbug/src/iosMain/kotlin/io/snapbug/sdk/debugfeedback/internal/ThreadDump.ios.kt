package io.snapbug.sdk.debugfeedback.internal

import platform.Foundation.NSThread

internal actual fun captureThreadDump(): String = try {
    val isMain = NSThread.isMainThread()
    val header = if (isMain) "\"main\" (current thread)" else "\"${NSThread.currentThread.name ?: "thread"}\" (current thread)"
    val frames = NSThread.callStackSymbols.joinToString("\n") { "    $it" }
    "// iOS best-effort: current + main thread only\n$header\n$frames"
} catch (t: Throwable) {
    ""
}
