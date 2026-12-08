package io.snapbug.sdk.debugfeedback.internal

import kotlinx.serialization.json.JsonObject

/** Generate a unique task ID like "fb-<timestamp>-<short-uuid>". */
internal expect fun generateTaskId(): String

/** Current wall-clock time in milliseconds. */
internal expect fun currentTimeMillis(): Long

/** Device info (manufacturer, model, OS version, etc.) as JSON. */
internal expect fun buildDeviceContext(): JsonObject

/** Log a warning message. */
internal expect fun logWarning(tag: String, message: String)

/** Log an error with optional throwable. */
internal expect fun logError(tag: String, message: String, throwable: Throwable? = null)

/** ISO-8601 в UTC с миллисекундами: `2026-09-16T08:53:54.327Z`. */
internal expect fun isoTimestamp(millis: Long): String
