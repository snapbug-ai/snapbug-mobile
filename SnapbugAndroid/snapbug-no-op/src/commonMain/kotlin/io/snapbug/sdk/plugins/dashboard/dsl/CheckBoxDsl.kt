package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder

@DashboardDsl
fun ContainerBuilder.checkBox(
    id: String,
    label: String,
    value: Boolean,
    onUpdated: (Boolean) -> Unit = {},
) = Unit
