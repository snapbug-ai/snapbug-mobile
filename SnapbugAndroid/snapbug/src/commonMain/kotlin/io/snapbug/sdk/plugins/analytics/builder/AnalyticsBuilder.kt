@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.plugins.analytics.builder

import io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import io.snapbug.sdk.utils.currentTimeMillis
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

class AnalyticsBuilder(
    val analyticsTableId: String,
    private val analyticsPlugin: SnapbugAnalyticsPlugin?,
) {
    fun logEvents(vararg events: AnalyticsEvent) {
        this.logEvents(events.toList())
    }

    fun logEvents(events: List<AnalyticsEvent>) {
        val analyticsItems = events.map {
            AnalyticsItem(
                id = Uuid.random().toString(),
                analyticsTableId = analyticsTableId,
                eventName = it.eventName,
                createdAt = currentTimeMillis(),
                properties = it.properties,
            )
        }
        analyticsPlugin?.registerAnalytics(analyticsItems)
    }
}
