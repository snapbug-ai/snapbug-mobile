package io.snapbug.sdk.plugins.logs

/**
 * Canonical single-line format for a buffered log entry attached to `logs.txt`.
 * Mirrors Android's `LogCollector.formatEntry` ("level/tag: message") so the
 * report artifact is consistent across platforms.
 */
internal fun formatLogLine(level: String, tag: String, message: String): String =
    "$level/$tag: $message"
