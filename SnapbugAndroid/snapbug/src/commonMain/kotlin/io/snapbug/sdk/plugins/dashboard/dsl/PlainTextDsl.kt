package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.PlainTextConfig

@DashboardDsl
fun ContainerBuilder.plainText(label: String, value: String) {
    add(
        PlainTextConfig(
            label = label,
            value = value,
            type = "text",
        )
    )
}

@DashboardDsl
fun ContainerBuilder.json(label: String, value: String) {
    add(
        PlainTextConfig(
            label = label,
            value = value,
            type = "json",
        )
    )
}
