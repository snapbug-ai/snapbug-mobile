package io.snapbug.sdk.debugfeedback

/** No-op twin of the iOS Swift helper: same signature, sends nothing. */
object SnapbugAnalyticsHelper {

    @Suppress("UNUSED_PARAMETER")
    fun sendEvent(trackerName: String, eventName: String, properties: Map<String, String>) = Unit
}
