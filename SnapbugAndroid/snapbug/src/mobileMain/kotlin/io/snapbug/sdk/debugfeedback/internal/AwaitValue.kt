package io.snapbug.sdk.debugfeedback.internal

import kotlinx.coroutines.delay

/**
 * Polls [read] until it yields a value, giving up after [attempts] reads.
 * Used where the overlay needs the SDK singleton that may not be wired up yet; a reader
 * that throws counts as "not ready", since reading the instance too early does exactly that.
 */
internal suspend fun <T : Any> awaitValue(
    attempts: Int,
    intervalMs: Long,
    read: () -> T?,
): T? {
    repeat(attempts) { attempt ->
        val value = runCatching(read).getOrNull()
        if (value != null) return value
        if (attempt < attempts - 1) delay(intervalMs)
    }
    return null
}
