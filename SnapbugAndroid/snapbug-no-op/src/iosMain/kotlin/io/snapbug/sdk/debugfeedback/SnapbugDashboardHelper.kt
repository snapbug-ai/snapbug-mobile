package io.snapbug.sdk.debugfeedback

/** No-op twin of the iOS Swift helper: same signature, pushes nothing. */
object SnapbugDashboardHelper {

    @Suppress("UNUSED_PARAMETER")
    fun updateSection(
        dashboardId: String,
        sectionName: String,
        texts: Map<String, String>,
        jsonLabel: String? = null,
        jsonValue: String? = null,
        markdownLabel: String? = null,
        markdownValue: String? = null,
    ) = Unit
}
