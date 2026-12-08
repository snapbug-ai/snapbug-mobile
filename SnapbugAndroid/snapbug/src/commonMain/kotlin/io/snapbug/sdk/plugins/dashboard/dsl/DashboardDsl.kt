package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.DashboardBuilder
import io.snapbug.sdk.plugins.dashboard.model.DashboardConfig

@DslMarker
annotation class DashboardDsl

fun dashboardConfig(id: String, block: DashboardBuilder.() -> Unit): DashboardConfig {
    val builder = DashboardBuilder(id = id)
        .apply {
            block()
        }
    return builder.build()
}
