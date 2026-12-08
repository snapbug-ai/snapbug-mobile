package io.snapbug.sdk.plugins.analytics

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.plugins.analytics.builder.AnalyticsBuilder

fun Snapbug.Companion.analytics(analyticsTableId: String): AnalyticsBuilder =
    AnalyticsBuilder(
        analyticsTableId = analyticsTableId,
        analyticsPlugin = instance?.getPlugin(SnapbugAnalyticsPlugin::class),
    )
