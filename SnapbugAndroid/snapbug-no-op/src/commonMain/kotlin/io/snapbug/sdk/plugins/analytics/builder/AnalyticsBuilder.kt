package io.snapbug.sdk.plugins.analytics.builder

import io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent

class AnalyticsBuilder(
    val analyticsTableId: String,
    private val analyticsPlugin: SnapbugAnalyticsPlugin?,
) {
    fun logEvents(vararg events: AnalyticsEvent) {
        // no-op
    }

    fun logEvents(events: List<AnalyticsEvent>) {
        // no-op
    }
}
