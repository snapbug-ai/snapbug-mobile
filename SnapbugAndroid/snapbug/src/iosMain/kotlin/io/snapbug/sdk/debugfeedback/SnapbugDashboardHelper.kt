package io.snapbug.sdk.debugfeedback

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.plugins.dashboard.SnapbugDashboardPlugin
import io.snapbug.sdk.plugins.dashboard.builder.SectionBuilder
import io.snapbug.sdk.plugins.dashboard.dsl.json
import io.snapbug.sdk.plugins.dashboard.dsl.markdown
import io.snapbug.sdk.plugins.dashboard.dsl.text
import io.snapbug.sdk.plugins.dashboard.model.DashboardConfig

/**
 * Swift-friendly helper for pushing a dashboard section.
 * Wraps the Kotlin dashboard DSL (receiver lambdas are not usable from Swift).
 * Re-pushing with the same [dashboardId] replaces the dashboard's content,
 * and the plugin re-sends the cached config on every reconnect.
 */
object SnapbugDashboardHelper {

    fun updateSection(
        dashboardId: String,
        sectionName: String,
        texts: Map<String, String>,
        jsonLabel: String? = null,
        jsonValue: String? = null,
        markdownLabel: String? = null,
        markdownValue: String? = null,
    ) {
        val plugin = try {
            Snapbug.instance?.getPlugin(SnapbugDashboardPlugin::class)
        } catch (_: Throwable) {
            null
        } ?: return

        val builder = SectionBuilder(sectionName)
        texts.forEach { (label, value) -> builder.text(label, value) }
        if (jsonLabel != null && jsonValue != null) builder.json(jsonLabel, jsonValue)
        if (markdownLabel != null && markdownValue != null) builder.markdown(markdownLabel, markdownValue)

        plugin.registerDashboard(
            DashboardConfig(id = dashboardId, containers = listOf(builder.build())),
        )
    }
}
