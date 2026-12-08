package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.ButtonConfig

@DashboardDsl
fun ContainerBuilder.button(
    text: String,
    id: String,
    onClick: () -> Unit,
) {
    add(
        ButtonConfig(
            text = text,
            id = id,
            onClick = onClick,
        )
    )
}
