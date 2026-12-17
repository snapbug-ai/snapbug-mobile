package io.snapbug.sdk.debugfeedback.internal

import kotlinx.serialization.json.JsonObject

/** Generate a unique task ID like "fb-<timestamp>-<short-uuid>". */
internal expect fun generateTaskId(): String

internal expect fun currentTimeMillis(): Long

/** Device info (manufacturer, model, OS version, etc.) as JSON. */
internal expect fun buildDeviceContext(): JsonObject

internal expect fun logWarning(tag: String, message: String)

internal expect fun logError(tag: String, message: String, throwable: Throwable? = null)

/** ISO-8601 in UTC with milliseconds: `2026-09-16T08:53:54.327Z`. */
internal expect fun isoTimestamp(millis: Long): String
