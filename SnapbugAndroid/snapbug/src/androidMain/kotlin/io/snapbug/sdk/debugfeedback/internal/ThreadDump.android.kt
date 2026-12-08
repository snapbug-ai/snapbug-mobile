package io.snapbug.sdk.debugfeedback.internal

internal actual fun captureThreadDump(): String = renderAllThreadsAndroid()

private fun renderAllThreadsAndroid(): String = try {
    Thread.getAllStackTraces().entries
        .sortedBy { it.key.name }
        .joinToString("\n\n") { (thread, frames) ->
            buildString {
                append('"').append(thread.name).append("\" (").append(thread.state).append(")")
                frames.forEach { append("\n    at ").append(it.toString()) }
            }
        }
} catch (t: Throwable) {
    ""
}
