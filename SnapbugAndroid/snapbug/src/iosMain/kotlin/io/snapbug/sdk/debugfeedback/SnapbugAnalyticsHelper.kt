package io.snapbug.sdk.debugfeedback

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin
import io.snapbug.sdk.plugins.analytics.builder.AnalyticsBuilder
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.AnalyticsPropertiesConfig

/**
 * Swift-friendly helper for sending analytics events.
 * Wraps Snapbug.analytics() extension which is not exported to ObjC/Swift.
 */
object SnapbugAnalyticsHelper {

    fun sendEvent(trackerName: String, eventName: String, properties: Map<String, String>) {
        val plugin = try {
            Snapbug.instance?.getPlugin(SnapbugAnalyticsPlugin::class)
        } catch (_: Throwable) { null }

        val builder = AnalyticsBuilder(
            analyticsTableId = trackerName,
            analyticsPlugin = plugin,
        )
        val props = properties.map { (k, v) -> AnalyticsPropertiesConfig(name = k, value = v) }
        builder.logEvents(AnalyticsEvent(eventName = eventName, properties = props.toTypedArray()))
    }
}
