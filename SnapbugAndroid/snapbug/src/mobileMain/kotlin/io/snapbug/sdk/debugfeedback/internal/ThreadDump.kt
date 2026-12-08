package io.snapbug.sdk.debugfeedback.internal

/**
 * Captures a plain-text stack trace of the app at the moment of the call.
 * Android/JVM: all live threads. iOS: best-effort current + main thread.
 * Returns an empty string on failure or where unsupported. Never throws.
 */
internal expect fun captureThreadDump(): String
