package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.MarkdownConfig

@DashboardDsl
fun ContainerBuilder.markdown(label: String, value: String) {
    add(MarkdownConfig(label = label, value = value))
}
