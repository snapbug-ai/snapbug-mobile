package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder

@DashboardDsl
fun ContainerBuilder.button(
    text: String,
    id: String,
    onClick: () -> Unit,
) = Unit
