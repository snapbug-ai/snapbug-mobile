package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.HtmlConfig

@DashboardDsl
fun ContainerBuilder.html(label: String, value: String) {
    add(HtmlConfig(label = label, value = value))
}
