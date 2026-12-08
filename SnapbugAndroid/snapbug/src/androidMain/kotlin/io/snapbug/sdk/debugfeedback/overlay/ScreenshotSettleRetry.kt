package io.snapbug.sdk.debugfeedback.overlay

/**
 * Runs a screenshot capture and, if it fails, gives the window one settle interval and
 * tries exactly once more against a freshly read target.
 *
 * Why the retry is needed: `hostForeground` is set from `onActivityResumed`, and onResume
 * lands *before* the window has drawn a frame. A capture that starts in that gap — a
 * report taken right after the host app returns to the front — hits a window with no
 * backing surface and PixelCopy throws `Window doesn't have a backing surface!`. The
 * bring-to-front path already waits out a settle interval for exactly this reason; a host
 * that is already marked foreground skipped the wait entirely and simply failed.
 *
 * Generic over the target so this stays free of Android types and can be host-tested.
 */
internal suspend fun <T : Any, R : Any> captureWithSettleRetry(
    readTarget: () -> T?,
    capture: (T) -> R?,
    settle: suspend () -> Unit,
): R? {
    val first = readTarget() ?: return null
    capture(first)?.let { return it }

    settle()

    // Re-read rather than reusing `first`: the Activity that finally has a drawn window
    // may not be the one we started from.
    val second = readTarget() ?: return null
    return capture(second)
}
