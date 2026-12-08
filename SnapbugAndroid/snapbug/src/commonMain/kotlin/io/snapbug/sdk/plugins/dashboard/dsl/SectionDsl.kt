package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.DashboardBuilder
import io.snapbug.sdk.plugins.dashboard.builder.SectionBuilder

@DashboardDsl
fun DashboardBuilder.section(name: String, block: SectionBuilder.() -> Unit) {
    val builder = SectionBuilder(name).apply {
        block()
    }

    add(builder.build())
}
