package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.CheckBoxConfig

@DashboardDsl
fun ContainerBuilder.checkBox(
    id: String,
    label: String,
    value: Boolean,
    onUpdated: (Boolean) -> Unit = {},
) {
    add(
        CheckBoxConfig(
            id = id,
            label = label,
            value = value,
            onUpdated = onUpdated,
        )
    )
}
