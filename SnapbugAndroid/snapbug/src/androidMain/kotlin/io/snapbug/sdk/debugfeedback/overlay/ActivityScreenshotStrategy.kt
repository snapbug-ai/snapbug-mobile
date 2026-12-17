package io.snapbug.sdk.debugfeedback.overlay

import android.app.Activity
import android.app.Service
import android.content.Intent
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.internal.ScreenshotCapture
import io.snapbug.sdk.debugfeedback.internal.generateTaskId
import kotlinx.coroutines.delay

/**
 * Screenshot strategy that captures the current Activity's View hierarchy
 * via [ScreenshotCapture] (PixelCopy on API 26+, legacy draw on older).
 *
 * The bubble is a system overlay, so it stays tappable while the host app sits
 * in the background — but PixelCopy can only read a window that still has a
 * backing surface, and a backgrounded Activity has none ("Window doesn't have a
 * backing surface!"). Rather than fail with a toast, bring the host app forward
 * first and capture once it is resumed.
 */
internal class ActivityScreenshotStrategy : ScreenshotStrategy {

    override suspend fun capture(service: Service): ScreenshotResult? {
        // The host's screen, not ours: a Snapbug screen may have been the last to resume (see captureTarget).
        val activity = SnapbugDebugFeedbackSdk.captureTarget() ?: return null
        if (!SnapbugDebugFeedbackSdk.isHostForeground() || SnapbugDebugFeedbackSdk.currentActivity() !== activity) {
            bringToFront(activity)
            // On timeout fall through and try anyway: the flag can be wrong for a
            // host that never re-resumes, and the old behaviour (attempt, then a
            // toast if PixelCopy refuses) is better than refusing outright.
            awaitForeground()
        }
        val taskId = generateTaskId()
        // Re-read on every attempt: whatever comes back to the front may not be the
        // Activity we started from (the task can restore to a different top Activity).
        val file = captureWithSettleRetry(
            readTarget = { SnapbugDebugFeedbackSdk.captureTarget() },
            capture = { activity -> ScreenshotCapture.capture(activity, taskId) },
            settle = { delay(SETTLE_MS) },
        ) ?: return null
        return ScreenshotResult.FilePath(path = file.absolutePath, taskId = taskId)
    }

    private fun bringToFront(activity: Activity) {
        val intent = Intent(activity, activity.javaClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { activity.startActivity(intent) }
    }

    /** Polls until the host app reports itself resumed, or [TIMEOUT_MS] elapses. */
    private suspend fun awaitForeground(): Boolean {
        var waited = 0L
        while (waited < TIMEOUT_MS) {
            if (SnapbugDebugFeedbackSdk.isHostForeground()) {
                // onResume lands before the window has drawn a frame; PixelCopy
                // needs that frame, so give it one settle interval.
                delay(SETTLE_MS)
                return true
            }
            delay(POLL_MS)
            waited += POLL_MS
        }
        return false
    }

    private companion object {
        const val POLL_MS = 50L
        const val TIMEOUT_MS = 2_000L
        const val SETTLE_MS = 250L
    }
}
