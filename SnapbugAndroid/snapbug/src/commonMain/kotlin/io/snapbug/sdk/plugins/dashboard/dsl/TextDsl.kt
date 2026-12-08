package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.LabelConfig
import io.snapbug.sdk.plugins.dashboard.model.config.TextConfig

@DashboardDsl
fun ContainerBuilder.text(label: String, value: String, color: Int? = null) {
    add(TextConfig(label = label, value = value, color = color))
}

@DashboardDsl
fun ContainerBuilder.label(label: String, color: Int? = null) {
    add(LabelConfig(label = label, color = color))
}
