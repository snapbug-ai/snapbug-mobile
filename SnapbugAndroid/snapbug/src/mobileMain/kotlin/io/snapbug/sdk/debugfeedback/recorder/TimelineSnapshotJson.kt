package io.snapbug.sdk.debugfeedback.recorder

import io.snapbug.sdk.debugfeedback.internal.logError
import kotlinx.serialization.json.Json

internal object TimelineSnapshotJson {

    private const val TAG = "SnapbugTimeline"

    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    /** `null` if the timeline is off or the snapshot failed to serialize. */
    fun build(taskId: String): String? {
        val snapshot = TimelineStore.snapshot() ?: return null
        return try {
            json.encodeToString(
                TimelineSnapshotBody.serializer(),
                TimelineSnapshotBody(taskId = taskId, snapshot = snapshot),
            )
        } catch (t: Throwable) {
            logError(TAG, "Failed to encode timeline snapshot", t)
            null
        }
    }
}
